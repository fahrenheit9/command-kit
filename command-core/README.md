# Command core

A framework-neutral Java command bus for the write side of CQRS. Production code depends only on the JDK.

See the [nullability inventory](NULLABILITY.md) for constructor inputs, results and extension callbacks.

- `Command<R>`: typed business payload marker, with no transport or idempotency fields.
- `CommandHandler`: runtime method metadata, with no Spring dependency.
- `CommandBus` / `CommandDispatcher`: synchronous routing to one handler, returning the result type declared by the command.
- `Command<Void>` for commands without a result. Use `registerVoid` with a consumer.
  `NoResult` is deprecated in 0.7.0 and scheduled for removal in 0.8.0.
- `CommandGateway`: assigns a server `CommandId` and delegates durable replay handling to `CommandExecutionStore`.
- `IdempotencyKey`: client retry identity, distinct from the server execution identity.
- `CommandReceipt`: technical acceptance metadata, separate from the handler's business result.

An execution-store adapter must reserve the retry key atomically, reject a conflicting type or fingerprint,
execute the supplied handler only for a new key, persist its result in the same transaction, and
return the original receipt and result on replay. Handler or persistence failure must roll back the reservation.
Keyed submissions need a `CommandFingerprint`. Use stable input bytes in plain
Java. The String overload rejects malformed Unicode instead of replacing it
during UTF-8 encoding. The Spring adapter fingerprints the submitted JSON data automatically.

The library deliberately contains no message model, outbox schema, JDBC code, or application migrations.
The host application owns persistence and the atomic persistence of `R`.

Use `CommandGateway.builder(bus).observer(observer).build()` for synchronous attempt
notifications. Mark expected domain exceptions with `BusinessFailure` or use
`.failureClassifier(classifier)` to map exceptions you cannot change.
Unrecognized failures after authorization default to `INFRASTRUCTURE`.
See [classification precedence](../docs/guide/audit.md#classify-failures).
Only an explicit `.auditExtractor(extractor)`
shares selected command fields with observers. See [gateway lifecycle and audit](../docs/guide/audit.md) for
event order, failure isolation and host transaction responsibilities.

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
Null interceptors and validators without a bound type fail during setup.

## Interceptor selection and execution

1. Authorization runs before selection and before gateway retry lookup.
   A replay returns the stored execution without evaluating interceptor predicates.
2. The pipeline builds the chain from last registration to first. For each
   interceptor it checks `supports(commandType)` once. Only a match triggers
   `supports(commandType, context)`, which defaults to `true`. Both must pass.
   Keep predicates free of side effects. An exception stops chain construction.
3. Selected interceptors enter in registration order. Each call to
   `chain.proceed()` delegates to the next stage. Returning or throwing without
   proceeding skips all remaining stages, including validation and the handler.
4. Matching validators run in registration order before the handler. Filtering
   out an interceptor leaves validation in place. A rejection stops dispatch.
5. Results and exceptions unwind through entered interceptors in reverse order.
   Use `finally` for cleanup on both paths.

For example, an interceptor can narrow its existing type filter to a region
using trusted host metadata. Missing attributes exclude this interceptor.

```java
@Override
public boolean supports(Class<? extends Command<?>> type, CommandContext context) {
    return "eu".equals(context.metadata().attributes().get("region"));
}
```

Keep mandatory authorization in the authorizer. Avoid logging metadata values.

## Command context

Existing calls to `bus.dispatch(command)` and `gateway.execute(submission)`
work unchanged. The built-in buses and gateway bind an immutable
`CommandContext` to the calling thread. A handler or interceptor can inspect
the optional context without adding a method parameter.

```java
CommandContext.current().ifPresent(context -> {
    var operation = context.correlationId();
    var attempt = context.commandId();
    var parent = context.causationId();
});
```

| Value | Meaning |
| --- | --- |
| `commandId()` | Fresh server ID for each dispatch or gateway attempt. The gateway, store, interceptors and handler share it. |
| `correlationId()` | UUID shared by the operation. Generated at the root by default. |
| `causationId()` | Immediate parent command ID, or null for a root. |
| `metadata()` | Correlation UUID and immutable host attributes, available through `metadata().attributes()`. |

A nested public dispatch starts a child even when it uses another bus.
Passing through a pipeline layer keeps the same attempt. Each child inherits
the operation metadata. Supply retry keys explicitly on individual
submissions. A parent key never becomes a child key.

### Provide attributes automatically

Configure one provider on the bus builder. The same provider applies to
direct dispatch and to a gateway constructed with this bus.

```java
var bus = CommandBus.builder()
        .metadataProvider(() -> Map.of("pod", System.getenv().getOrDefault("HOSTNAME", "unknown")))
        .register(Greet.class, command -> "Hello, " + command.name() + "!")
        .build();
```

Read attributes through `CommandContext.current().orElseThrow().metadata().attributes()`.
Each root gets a fresh immutable snapshot before scope resolution and storage.
Children inherit it. A replay sees current attributes and the original receipt.
A provider must return a non-null map. Exceptions propagate before dispatch.
Read host state directly inside the provider to avoid recursively starting
another command.

For a custom bus or proxy, call `.metadataProvider(provider)` on the gateway builder.
An explicit provider takes precedence for
gateway submissions. A custom bus owns its standalone dispatch behavior.

### Supply trusted metadata

Use `CommandContext.withMetadata` to share host-defined attributes across
synchronous commands. For example, given the greeting bus above:

```java
var metadata = new CommandMetadata(null, Map.of("locale", "en"));
String greeting = CommandContext.withMetadata(metadata, () -> bus.dispatch(new Greet("Ada")));
```

A null correlation ID generates a UUID. The default attribute map is empty.
The constructor copies the map and rejects nulls, blank keys or values and
control characters. Keep unverified client data out of host attributes.
Correlation IDs are for tracing only.

The callback can issue multiple roots with the same explicit metadata.
Each root adds a fresh provider snapshot. Duplicate keys between the two
maps raise `IllegalArgumentException`. The original map stays unchanged.
`currentMetadata()` is available throughout the callback, while `current()`
is empty between commands. Replacing an active scope raises
`IllegalStateException`. Each synchronous call restores the previous context
on return or failure. Other threads do not inherit it. Invoke the store's
handler supplier synchronously on the calling thread.

A custom `CommandBus` called by the gateway sees its active context. For
standalone dispatch, a custom implementation can extend `ContextualCommandBus`
and implement `dispatchInContext`. Use `forward(delegate, command)` to continue
the same attempt and public `dispatch` to start a child. Forward the original
command instance so the delegate can recognize the handoff through a proxy.
Once the handler starts, dispatching even the same instance creates a child.

### How synchronous handoff works

`OPERATION` holds optional host metadata for the duration of `withMetadata`.
`CURRENT` holds the active attempt and takes precedence in `currentMetadata()`.
A standalone dispatch starts at the same root step as a gateway call.

```mermaid
sequenceDiagram
    participant H as Host
    participant G as Gateway
    participant P as Retrying proxy
    participant B as Contextual bus
    participant C as Nested bus
    H->>G: Execute command x
    Note over G: Root A, no parent. Use host correlation ID or generate one.<br/>Merge host attributes with fresh provider attributes. Reject duplicates.
    G->>P: Forward x with identity marker on A
    P->>B: Dispatch original x
    Note over B: Reuse A and hide marker during handling
    B->>C: Handler dispatches the same x
    Note over C: Child B gets a fresh ID, parent A and A's metadata
    C-->>B: Throw and restore A
    B-->>P: Propagate failure and restore marker on A
    alt Advice retries
        P->>B: Dispatch original x again
        Note over B: Reuse A and hide marker again
        B-->>P: Return and restore marker
        P-->>G: Return result
    else Failure escapes
        P-->>G: Throw
    end
    Note over G: Restore previous marker, then clear root attempt
    G-->>H: Return or throw with host scope restored
```

The marker matches by reference (`==`). An equal copy starts a child.
Each forwarding layer saves and restores its previous marker in `finally`.
A nested gateway execution always creates a child. Only roots consult the
provider. When the host callback exits, even exceptionally, its metadata
is removed before the thread can run another operation.

### Diagnosing duplicate attributes

If a root fails with `Duplicate command metadata attribute`, compare the
host and provider key sets in memory using the snapshots from that call.
Record only the collision count and fixed source labels by default. Keep
values and untrusted key names out of logs, traces and metric labels.
For more detail, map known keys to allowlisted diagnostic labels and group
unknown keys together. Assign each conflicting attribute to one source.
Even identical values conflict.

### Revisiting ScopedValue

Keep the two thread-local scopes while Java 21 is the minimum. Reconsider
`ScopedValue` when the minimum JDK offers it without preview flags and
lexical bindings simplify restoration. A prototype should pass the same
nested dispatch, proxy retry, failure and worker reuse tests, preserve
attempt-local marker and authorization state, and keep asynchronous
propagation explicit. Check inheritance across task boundaries before
adopting it.

## Use the gateway

```java
var gateway = CommandGateway.builder(bus).authorizer(CommandAuthorizer.PERMIT_ALL).executionStore(store).build();
var command = new Greet("Ada");
var direct = gateway.execute(new CommandSubmission<>(command, "greet"));

var key = new IdempotencyKey(UUID.randomUUID());
var fingerprint = CommandFingerprinter.SHA256.fingerprint("{\"name\":\"Ada\"}");
var submission = new CommandSubmission<>(command, "greet", key, fingerprint);
CommandExecution<String> first = gateway.execute(submission);
CommandExecution<String> replay = gateway.execute(submission);
```

`direct` bypasses storage. `first` and `replay` have the same receipt and result.
Only `replay.replayed()` is true. Without a store use `new CommandGateway(bus)`.
Append `IdempotencyPolicy.REQUIRED, null` to require keys with global scope.
A missing or forbidden key raises `IdempotencyPolicyException`.

## Authorize submissions

Supply a `CommandAuthorizer` to check trusted application state on every attempt.
Here `permissions` is a host service that throws to deny access.

```java
CommandAuthorizer policy = command -> permissions.requireAccess(command);
var gateway = CommandGateway.builder(bus).authorizer(policy).executionStore(store).build();
```

Without a store use `new CommandGateway(bus, policy)`. The gateway binds the
context and checks access before key validation, scope resolution or store
access. Each retry gets a fresh check. Protect additional result-specific
permissions in the store.

When migrating, remove `CommandBus.authorizer()` overrides and pass the policy
directly as the second gateway argument. This replaces `CommandGateway.Extensions`.
Use `CommandAuthorizer.PERMIT_ALL` only when every caller may read stored results.
Direct dispatch bypasses gateway-only rules. To enforce a shared policy in a
custom contextual bus, call `CommandContext.authorizeOnce(policy, command)` in
both paths using the same policy instance and command object.

## Scoped retry keys

By default, keyed submissions share a global namespace. Existing stores keep
their own key handling. For isolation, supply a `ScopedCommandExecutionStore`
and a resolver. Here `workspace.requireId()` reads a verified workspace ID
from a host service or throws if unavailable.

```java
IdempotencyScopeResolver resolver = () -> IdempotencyScope.of("workspace", workspace.requireId());
var gateway = CommandGateway.builder(bus)
        .authorizer(policy)
        .executionStore(store)
        .scopeResolver(resolver)
        .build();
var result = gateway.execute(submission);
```

Reusing a key with a different command type or payload in the same scope
causes a conflict. Keep scope components separate and preserve their exact
case. Never derive identity from the payload, correlation UUID or retry key.

The gateway resolves scope once for each permitted keyed submission before
calling the store. A configured resolver returning null or global, or throwing
`IdempotencyPolicyException` for invalid components, now causes an
`IllegalStateException` in the gateway. Other resolver exceptions propagate before
lookup or execution. Unkeyed calls skip scope resolution. A resolver with
an incompatible or absent store fails gateway construction.

### Store compatibility and migration

Replace `submission.payload()` with `submission.fingerprint().value()` for
storage. Compare the full value, including version and key ID. Reject legacy
entries as conflicts until they expire. Keep the command and submission out
of storage. See [ADR 0013](../docs/adr/0013-command-fingerprints.md).

The `CommandExecutionStore` method signature is unchanged. To opt in, implement `ScopedCommandExecutionStore.executeScoped`.
Its first parameter is the scope, followed by the existing submission,
candidate receipt and handler. The gateway calls `executeScoped` directly
for every keyed submission to a scoped store. Without a resolver it passes
`IdempotencyScope.GLOBAL`. The original three-argument method remains
available for callers using the base store interface.

1. Use the complete pair of scope and original retry key for atomic reservation,
   lookup, uniqueness, result persistence and cleanup. Keep the receipt and
   fingerprint unchanged. The [example store](../examples/spring-demo/src/main/java/ovh/fahrenheit/commandkit/example/infrastructure/InMemoryExecutionStore.java)
   uses an immutable composite key under a process-local lock.
2. Persist the ordered scope components losslessly. For example, use a canonical
   JSON array with exact comparison and a non-null scope column. Reserve the
   empty array for global entries. Never concatenate components with a delimiter
   or persist the redacted `toString()` value.
3. Before changing the resolver or enabling isolation, migrate existing entries
   using verified ownership or drain the retry window under the old policy.
   Switching namespaces without migration can execute old retries again.
   Never fall back to global entries on a scoped miss.

A scope determines which records can match. The host must still authorize
each request and the disclosure of stored results.

## Store contract

The current attempt ID matches the candidate receipt, including during replay
lookup. On a hit, return the original receipt unchanged. The handler pipeline
does not run, and the fresh attempt ID remains available to the store through
`CommandContext.current()`. Metadata is outside the fingerprint and
the receipt. The host remains responsible for authorization and scoped lookup.

The store receives only keyed submissions. The submission still contains the live
command during execution. Never retain or log it. Its generic method ties a command
to its result type, including `Void` with a null result.

```java
<R> CommandExecution<R> execute(
        CommandSubmission<R> submission,
        CommandReceipt candidate,
        Supplier<R> handler);
```

1. Scope the key to the caller and atomically reserve it or read its committed entry.
2. On retry, verify the original command type and complete fingerprint. Reject conflicts
   with `IdempotencyConflictException`. Return `stored.asReplay()` without calling the supplier.
3. For a fresh key, invoke the supplier once and create `new CommandExecution<>(candidate, result)`.
   Persist the fingerprint, receipt and a stable snapshot of the typed result in the same transaction
   as business changes. Preserve null results. Roll back the reservation on failure.
4. Choose retention based on your retry window and privacy requirements. Use an outbox
   for external effects. For a durable store, version serialized results so a retry
   after deployment still returns the original business response.

A result returned inside an outer transaction remains provisional until commit.
If the outcome is uncertain, resubmit with the same scoped key and input after
the transaction ends. See [execution guarantees](../docs/adr/0014-execution-guarantees.md)
for concurrent submissions, rollback and recovery.

## Safe logging

Select individual fields for logs and traces. Use the command class name,
server command ID, correlation ID, duration and outcome when available.
Keep unique IDs out of metric tags. Log the exception class because exception
messages can contain rejected input.

`CommandSubmission.toString()` never formats the command. Retry keys, scopes
and fingerprints redact their values, including the key in a receipt.
`CommandExecution.toString()` shows only the server command ID and replay flag.

Structured loggers can read record components directly. Passing an entire
object to a serializer can expose inputs, results, metadata or raw keys even
when its diagnostic string is redacted. Keep these objects out of logs and
use typed accessors for persistence.
