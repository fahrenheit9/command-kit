# Command Kit test utilities

For inherited Jupiter tests against your own store, see the separate
[command-store-testkit](../command-store-testkit/README.md) module.

Add this dependency to the module under test. Set `command-kit.version` to the
same version as your other Command Kit modules. These helpers target 0.3.0
and later. For development builds, see [snapshot setup](../README.md#development-snapshots).

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-test</artifactId>
    <version>${command-kit.version}</version>
    <scope>test</scope>
</dependency>
```

Only `command-core` is required. There is no Spring auto-configuration or
test framework dependency. Create fresh instances for each test.

## Record dispatches

Use a recording bus when the code under test sends commands. Configure an
outcome for each exact class before invoking the caller.

```java
record Read(String value) implements Command<String> {
}

record Clear() implements Command<Void> {
}

var bus = new RecordingCommandBus();
bus.when(Read.class).thenReturn("result");
bus.when(Clear.class).thenReturn(null);

var result = bus.dispatch(new Read("input"));

bus.assertDispatched(new Read("input"));
bus.assertNotDispatched(Clear.class);
bus.assertDispatchCount(1);

bus.dispatch(new Clear());
bus.when(Clear.class).thenThrow(new IllegalStateException("Unavailable"));
```

The last configuration wins and applies to every subsequent dispatch.
An unconfigured command fails with `AssertionError`. Counts include failed
attempts. Positive assertions use equality, negative assertions use the exact
class. Assertion messages omit payloads. The bus retains command and result
references, so mutations can affect later assertions. It skips handlers,
validation and interceptors. Use the real bus to test those behaviors.

See the [compiled example](src/test/java/ovh/fahrenheit/commandkit/test/RecordingCommandBusTest.java)
for exception and void assertions.

## Test gateway retries

```java
var gateway = CommandGateway.builder(bus)
        .authorizer(CommandAuthorizer.PERMIT_ALL)
        .executionStore(new InMemoryCommandExecutionStore())
        .build();
```

Within one store instance, the same scope and key replay the original receipt
and result reference. Changing the command class, external type or fingerprint
raises `IdempotencyConflictException`. A failed handler releases the key.
The store serializes all executions, including unrelated keys, on one JVM
monitor. It retains entries for the lifetime of the instance.

There is no serialization, durable storage, cross-process coordination or
transactional rollback of business writes. Keep database integration tests
for those guarantees. The [Spring registration test](../examples/spring-demo/src/test/java/ovh/fahrenheit/commandkit/example/RegistrationReplayTest.java)
uses a real handler. The [PostgreSQL demo test](../examples/spring-postgresql/src/test/java/ovh/fahrenheit/commandkit/example/postgresql/PostgresDemoTest.java)
checks the demo's fingerprint configuration without starting a database.
