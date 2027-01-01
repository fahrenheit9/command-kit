# Testing commands

Use [writ-test](https://github.com/fahrenheit9/writ/tree/main/writ-test).<!-- dev --> For a development build, follow the [snapshot instructions](./installation#snapshots).<!-- end --> Use the same version as `writ-core`, set the artifact ID to `writ-test` and add `<scope>test</scope>` to the dependency. The helpers require only the core library.

## Record a dispatch and verify a retry

Use the `Greet` record from the [quick start](./quickstart). Import the core types, `java.util.UUID` and the two helpers from `ovh.fahrenheit.writ.test`. This test fails if the gateway dispatches the same request twice.

```java
var bus = new RecordingCommandBus();
bus.when(Greet.class).thenReturn("Hello, Ada!");

var gateway = CommandGateway.builder(bus)
        .authorizer(CommandAuthorizer.PERMIT_ALL)
        .executionStore(new InMemoryCommandExecutionStore())
        .build();
var request = new CommandSubmission<>(new Greet("Ada"), "Greet",
        new IdempotencyKey(UUID.randomUUID()),
        CommandFingerprinter.SHA256.fingerprint("Ada"));

var first = gateway.execute(request);
var retry = gateway.execute(request);

bus.assertDispatched(new Greet("Ada"));
bus.assertDispatchCount(1);
if (!retry.equals(first.asReplay())) {
    throw new AssertionError("Expected the original greeting to be replayed");
}
```

Use `assertNotDispatched(Greet.class)` when a caller should reject a request before dispatch. Configure `thenReturn(null)` for a void command or `thenThrow(failure)` for an exception. Failed attempts count too. An unconfigured command raises `AssertionError`.

## In-memory store limits

Use a fresh bus and store per test. Both retain references, so changes to mutable objects remain visible. Each store serializes execution within one instance. It cannot verify transaction rollback, durability or coordination across processes. Use the [PostgreSQL integration tests](./examples#postgresql) for database guarantees.

The [registration test](https://github.com/fahrenheit9/writ/blob/main/examples/spring-demo/src/test/java/ovh/fahrenheit/writ/example/RegistrationReplayTest.java) runs a real handler. The [fingerprint test](https://github.com/fahrenheit9/writ/blob/main/examples/spring-postgresql/src/test/java/ovh/fahrenheit/writ/example/postgresql/PostgresDemoTest.java) uses a recording bus to check that changed input is rejected before a second dispatch.

## Test a host execution store

Use the separate [writ-store-testkit module](https://github.com/fahrenheit9/writ/tree/main/writ-store-testkit)
to run inherited tests against a real store. In a Java 21 project with JUnit
Jupiter, add the following dependency at the same version as Writ.

```xml
<dependency>
    <groupId>ovh.fahrenheit.writ</groupId>
    <artifactId>writ-store-testkit</artifactId>
    <version>${writ.version}</version>
    <scope>test</scope>
</dependency>
```

Extend `ExecutionStoreContract` from `ovh.fahrenheit.writ.store.testkit`.
Implement `newStore(beforeReservation)`, `writeEffect(text)` and
`committedEffects()`. Each worker needs its own transaction against the same
data. Invoke the callback just before reservation on the worker connection.
Write effects inside the transaction and count committed rows outside it.
Reset data between tests. Use `clock()` to control receipt timestamps.

Run `mvn test` to check replay, null results, conflicts, rollback and retry
and two concurrent writers. Extend `ScopedExecutionStoreContract` for stores
that support isolated namespaces. Call `verifyExpiry` from a separate test
only if the store supports cleanup by completion time.

The [PostgreSQL fixture](https://github.com/fahrenheit9/writ/blob/main/examples/spring-postgresql/src/test/java/ovh/fahrenheit/writ/spring/PostgresExecutionStoreIT.java)
uses independent connections and checks expiration without sleeping.
The example below simulates business effects for a standalone JUnit project.
It also requires `writ-test` in test scope. Its last test verifies that
a store which forgets the first receipt fails the contract.

<<< ../../writ-store-testkit/src/test/java/consumer/StoreContractTest.java
