# Testing commands

Use [command-test](https://github.com/fahrenheit9/command-kit/tree/main/command-test) with Command Kit 0.3.0 or later. For a development build, follow the [snapshot instructions](./installation#snapshots). Use the same version as `command-core`, set the artifact ID to `command-test` and add `<scope>test</scope>` to the dependency. The helpers require only the core library.

## Record a dispatch and verify a retry

Use the `Greet` record from the [quick start](./quickstart). Import the core types, `java.time.Clock`, `java.util.UUID` and the two helpers from `ovh.fahrenheit.commandkit.test`. This test fails if the gateway dispatches the same request twice.

```java
var bus = new RecordingCommandBus();
bus.when(Greet.class).thenReturn("Hello, Ada!");

var gateway = new CommandGateway(bus, CommandAuthorizer.PERMIT_ALL,
        new InMemoryCommandExecutionStore(), Clock.systemUTC());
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

The [registration test](https://github.com/fahrenheit9/command-kit/blob/main/examples/spring-demo/src/test/java/ovh/fahrenheit/commandkit/example/RegistrationReplayTest.java) runs a real handler. The [fingerprint test](https://github.com/fahrenheit9/command-kit/blob/main/examples/spring-postgresql/src/test/java/ovh/fahrenheit/commandkit/example/postgresql/PostgresDemoTest.java) uses a recording bus to check that changed input is rejected before a second dispatch.
