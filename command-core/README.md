# Command core

A framework-neutral Java command pipeline. Production code depends only on the JDK.

- `Command<R>`: typed business payload marker, with no transport or idempotency fields.
- `CommandHandler`: runtime method metadata, with no Spring dependency.
- `CommandBus` / `CommandDispatcher`: synchronous routing to one handler, returning the result type declared by the command.
- `NoResult`: successful completion without an application result.
- `CommandGateway`: assigns a server `CommandId` and delegates durable replay handling to `CommandExecutionStore`.
- `IdempotencyKey`: client retry identity, distinct from the server execution identity.
- `CommandReceipt`: technical acceptance metadata, separate from the handler's business result.

An execution-store adapter must reserve the retry key atomically, reject a conflicting type/payload,
execute the supplied handler only for a new key, persist its result in the same transaction, and
return the original receipt and result on replay. Handler or persistence failure must roll back the reservation.
Keyed submissions need a canonical payload. The Spring adapter produces canonical JSON.

The library deliberately contains no message model, outbox schema, JDBC code, or application migrations.
The host application owns persistence and the atomic persistence of `R`.

Build and test from the repository root:

```sh
mvn -pl command-core -am test
```

## Build a bus without Spring

```java
record Greet(String name) implements Command<String> {
}

record Print(String message) implements Command<Void> {
}

var bus = CommandBus.builder()
        .register(Greet.class, command -> "Hello, " + command.name() + "!")
        .registerVoid(Print.class, command -> System.out.println(command.message()))
        .validator(Greet.class, command -> {
            if (command.name().isBlank()) {
                throw new CommandValidationException("Name is required");
            }
        })
        .build();

String greeting = bus.dispatch(new Greet("Ada"));
bus.dispatch(new Print(greeting));
```

Each call to `build()` snapshots the registrations. Duplicate handlers fail at
registration. Use `registerVoid` for consumers to avoid ambiguous Java lambda
overloads. Add `.interceptor(instance)` before building to wrap validation and
dispatch. Validators match exact command classes. Supply their type explicitly
in Java, where lambdas may erase their generic type. See the [executable example](../examples/plain-java).

## Use the gateway

```java
var gateway = new CommandGateway(bus, store, Clock.systemUTC());
var command = new Greet("Ada");
var direct = gateway.execute(new CommandSubmission<>(command, "greet"));

var key = new IdempotencyKey(UUID.randomUUID());
var submission = new CommandSubmission<>(command, "greet", key, "{\"name\":\"Ada\"}");
CommandExecution<String> first = gateway.execute(submission);
CommandExecution<String> replay = gateway.execute(submission);
```

`direct` bypasses storage. `first` and `replay` have the same receipt and result.
Only `replay.replayed()` is true. Without a store use `new CommandGateway(bus)`.
Pass `IdempotencyPolicy.REQUIRED` as a fourth constructor argument to require keys.
A missing or forbidden key raises `IdempotencyPolicyException`.

## Store contract

The store receives only keyed submissions. Its generic method ties a command
to its result type, including `Void` with a null result.

```java
<R> CommandExecution<R> execute(
        CommandSubmission<R> submission,
        CommandReceipt candidate,
        Supplier<R> handler);
```

1. Scope the key to the caller and atomically reserve it or read its committed entry.
2. On retry, verify the original command type and canonical payload. Reject conflicts
   with `IdempotencyConflictException`. Return `stored.asReplay()` without calling the supplier.
3. For a fresh key, invoke the supplier once and create `new CommandExecution<>(candidate, result)`.
   Persist the receipt and a stable snapshot of the typed result in the same transaction
   as business changes. Preserve null results. Roll back the reservation on failure.
4. Choose retention based on your retry window and privacy requirements. Use an outbox
   for external effects. For a durable store, version serialized results so a retry
   after deployment still returns the original business response.
