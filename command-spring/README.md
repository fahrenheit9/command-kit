# Spring command adapter

Spring/Jackson integration for `command-core`, independent of the messaging application.

- `CommandDecoder`: allowlisted type resolution, strict payload decoding, and canonical JSON submission metadata.
- `CommandHandlerScanner`: discovers annotated methods on eager singleton beans and builds the immutable dispatcher after singleton initialization.
- `CommandController<R>`: accepts `PUT /command` envelopes and returns separate server command IDs and client retry keys.

For idempotent submission, the host registers `CommandController<R>`, `CommandDecoder<R>`,
`CommandTypeRegistry<R>` and an `IdempotentCommandGateway<R>` backed by a
`CommandExecutionStore<R>`. The shared scanner and bus support commands with different result types.

For direct dispatch, the host registers `DirectCommandController`, `DirectCommandDecoder` and
`DirectCommandTypeRegistry`. The controller binds the allowlisted payload
and returns the typed result or an empty HTTP 204. The direct endpoint defaults to
`POST /api/commands` and uses no idempotency store.
The host application defines authentication and authorization for HTTP dispatch and command execution.
No implicit component scan of a host application's packages is required.

Annotated methods must be public instance methods, accept exactly one concrete command,
and return the result type declared by the command. Duplicate and invalid associations fail startup.
Invocation uses the final Spring proxy, preserving AOP interception. With a JDK proxy the method
must be present on the proxy interface. Runtime exceptions and errors are unwrapped; checked exceptions
are wrapped with their cause.

The controller performs no business persistence. The host decides how to map application errors such
as `IdempotencyConflictException` to HTTP (the POC returns 409).

Build and test both libraries without PostgreSQL or RabbitMQ:

```sh
mvn -pl command-spring -am test
```
