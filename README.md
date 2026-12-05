# Command Kit

**Typed command handling for Java, with explicit Spring integration and host-owned idempotency.**

Group related business commands in one application service. Keep transport, dispatching,
validation, and retry identities outside your domain.

**Status:** initial development extraction; not published to Maven Central. Java 21+, Spring Boot 3.5.

## A handler is a method

```java
public record Greet(String name) implements Command<Greeting> {
}

public class GreetingApplicationService {

    @CommandHandler
    public Greeting handle(Greet command) {
        return new Greeting("Hello, " + command.name() + "!");
    }
}
```

A service may handle several commands. Discovery validates method signatures and rejects duplicate
registrations at startup. Calls go through the final Spring proxy, preserving configured AOP advice.

## Modules

| Module | Responsibility |
| --- | --- |
| command-core | Command contracts, pipeline, validation, interceptors, receipt and retry identities |
| command-spring | Annotation discovery, strict Jackson decoding, Spring validation and REST controller |
| examples/spring-demo | Runnable HTTP example with a deliberately temporary in-memory execution store |

No RabbitMQ, PostgreSQL, application schema, or business model is bundled.
This is synchronous command dispatch; it does not provide asynchronous delivery or a query bus.

## Try it locally

```sh
mvn clean verify
java -jar examples/spring-demo/target/spring-demo-0.1.0-SNAPSHOT.jar
```

```sh
curl -i -X PUT http://localhost:8080/command \
  -H 'Content-Type: application/json' \
  -d '{"type":"Greet","data":{"name":"Ada"},"idempotencyId":"8b4de272-376f-4bbd-a6ce-5adb09de7c47"}'
```

Expect HTTP 202 and a receipt containing `commandId`, `idempotencyId`, `type`, `status`, and `acceptedAt`.
Repeat the request: the receipt remains identical and the handler is not called again.
Change `name` while keeping the key: HTTP 409. An unknown type or invalid payload returns HTTP 400.
Restarting the demo clears its in-memory data.

## Use in another project

Until the first release, run `mvn install` here and use these local development coordinates:

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-spring</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

Use command-core alone when Spring is unnecessary. Registration is explicit; this is not an
auto-configured Spring Boot starter. See the [working configuration](examples/spring-demo/src/main/java/ovh/fahrenheit/commandkit/example/DemoApplication.java).

## Direct HTTP dispatch

A single `CommandBus` can return a different result type for each command. Declare the result as
`Command<R>` and return that type from the annotated handler. Use `Command<Void>` with a `void` handler for a
successful command without a response body. Existing `Command<NoResult>` handlers can still return
`NoResult.INSTANCE`.

Register `DirectCommandController`, `DirectCommandDecoder`, and a `DirectCommandTypeRegistry` to
expose `POST /api/commands`. Requests carry `type` and `data`. The registry lists the exposed command
names and maps them to command classes. The host owns authentication and authorization and can
enforce them in HTTP middleware, a command interceptor, or a command handler. Results are returned with HTTP 200 and
`Command<Void>` and `NoResult.INSTANCE` with HTTP 204. The direct endpoint does not use the replay store.

## Idempotency boundary

`Command` holds business data. `CommandId` identifies a server execution. `IdempotencyKey` identifies
one client intent across retries. Neither should replace a domain entity's identifier.

The host implements `CommandExecutionStore<R>`. It must reserve the retry key atomically, compare the
command type and canonical payload, execute a new handler once, and commit its business result and
receipt in the same transaction. Failures must roll back the reservation. Concurrent retries must
resolve to the same receipt; conflicting inputs must be rejected.

The library supplies the contract, not a durable storage implementation. Atomicity applies only to
resources covered by that transaction. Use an outbox for external effects. Authentication,
authorization, retry-key scope and retention, HTTP error policy, and business persistence belong
to the host application. The HTTP receipt does not expose the business result.

## Documentation and development

- [Documentation website source](docs/index.html): overview, integration, lifecycle and boundaries.
- [Core API](command-core/README.md) and [Spring integration](command-spring/README.md).
- [Publishing to Maven Central and GitHub Pages](RELEASING.md).
- [Contributing](CONTRIBUTING.md), [security](SECURITY.md), [changelog](CHANGELOG.md).

Preview the site: `python3 -m http.server 8000 --directory docs`.
CI tests Java 21 and 25. No database or broker is needed.

Licensed under [MIT](LICENSE).
