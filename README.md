# Command Kit

[![Maven Central](https://img.shields.io/maven-central/v/ovh.fahrenheit.commandkit/command-core?style=flat)](https://central.sonatype.com/artifact/ovh.fahrenheit.commandkit/command-core)
[![Published snapshot](https://img.shields.io/badge/dynamic/xml?url=https%3A%2F%2Fcentral.sonatype.com%2Frepository%2Fmaven-snapshots%2Fovh%2Ffahrenheit%2Fcommandkit%2Fcommand-spring-starter%2Fmaven-metadata.xml&query=%2Fmetadata%2Fversioning%2Fversions%2Fversion%5Blast%28%29%5D&label=Snapshot&color=1d4ed8&style=flat)](#development-snapshots)
[![Verify](https://img.shields.io/github/actions/workflow/status/fahrenheit9/command-kit/ci.yml?branch=main&label=Verify&style=flat)](https://github.com/fahrenheit9/command-kit/actions/workflows/ci.yml)
[![Line coverage](https://img.shields.io/endpoint?url=https%3A%2F%2Ffahrenheit9.github.io%2Fcommand-kit%2Fcoverage%2Fbadge.json&style=flat)](https://fahrenheit9.github.io/command-kit/coverage/)
[![API compatibility](https://img.shields.io/endpoint?url=https%3A%2F%2Ffahrenheit9.github.io%2Fcommand-kit%2Fcompatibility%2Fbadge.json&style=flat)](https://fahrenheit9.github.io/command-kit/compatibility/)
[![License](https://img.shields.io/badge/license-MIT-blue.svg?style=flat)](LICENSE)

**A synchronous, type-safe Java command bus for the write side of CQRS.**
Dispatch a command and get its typed result with Spring Boot, explicit Spring wiring or Java 21+ alone.

[Quick start](#quick-start) · [Modules](#choose-your-integration) · [Try a retry](#http-contract) · [Documentation](https://fahrenheit9.github.io/command-kit/) · [Javadoc](https://fahrenheit9.github.io/command-kit/javadoc/) · [Releases](https://github.com/fahrenheit9/command-kit/releases)

> **Planned rename in 0.8.0.** We plan to rename Command Kit to **Writ**.
> Keep your current Maven coordinates and Java imports for 0.7.0.
> See [ADR 0016](docs/adr/0016-rename-to-writ.md) for the proposed migration.

## CQRS without prescribing your read side

Command Query Responsibility Segregation (CQRS) separates writes from reads.
Use Command Kit for writes and keep your query services. Both paths can run
locally or behind any transport, with shared or separate storage.

<!-- cqrs -->
```mermaid
flowchart TD
    caller([Caller]) -->|Command| bus["Command Kit<br/>Command bus + optional gateway<br/>Authorization · Validation · Idempotency"]
    caller -->|Query| queries[Query services]
    bus --> handlers[Command handlers]
    handlers --> domain[Domain model]
    queries --> model[Read model]
    domain --> db[("Data source(s)")]
    model --> db
    style bus fill:#1d4ed8,stroke:#1e40af,color:#ffffff
```

The [Spring Modulith example](examples/spring-modulith) dispatches `CreateUserCommand`
and reads the user through `users.findById(id)` on the same database.
No query bus or event sourcing is required.

## Quick start

### Stable release

Add the [Spring Boot starter](https://central.sonatype.com/artifact/ovh.fahrenheit.commandkit/command-spring-starter/0.7.0)
to your Maven dependencies. For plain Java, use `command-core` instead.

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-spring-starter</artifactId>
    <version>0.7.0</version>
</dependency>
```

For Spring Boot 4.2, define a payload and an eager singleton service in your
application package. Save each public type in its own file.

```java
public record Greet(@NotBlank String name) implements Command<String> {
}

@Service
public class GreetingApplicationService {

    @CommandHandler
    public String handle(Greet command) {
        return "Hello, " + command.name() + "!";
    }
}
```

Inject `CommandBus` and call `String greeting = bus.dispatch(new Greet("Ada"));`.
The starter checks Jakarta's `@NotBlank` before the handler runs. A blank name
raises `ConstraintViolationException`. See the [complete Boot application](examples/spring-bus),
[validation pipeline](docs/guide/pipeline.md) and [Maven and Gradle setup](docs/guide/installation.md).

### Plain Java

Use the same dependency version with artifact ID `command-core`. Omit the
Jakarta annotation on `Greet` and register the handler directly.

```java
var bus = CommandBus.builder()
        .register(Greet.class, command -> "Hello, " + command.name() + "!")
        .build();

String greeting = bus.dispatch(new Greet("Ada"));
```

See the [JDK-only example](examples/plain-java) and [plain Java guide](docs/guide/java.md).

## Choose your integration

Use the classpath. Packages named `.internal` are outside the supported Java API.
See [API boundaries and module-path support](docs/adr/0019-java-api-boundaries.md).

| Application | Maven artifact | How to start |
| --- | --- | --- |
| Spring Boot 4.2 | [command-spring-starter](command-spring-starter/README.md) | Inject `CommandBus` |
| Plain Java | [command-core](command-core/README.md) | Build a bus with `CommandBus.builder()` |
| Unit tests (0.3.0+) | [command-test](command-test/README.md) | Record commands or test gateway retries with Maven test scope |
| Store conformance (0.6.0+) | [command-store-testkit](command-store-testkit/README.md) | Run inherited JUnit Jupiter tests against a host store |
| Spring with explicit wiring | [command-spring](command-spring/README.md) | Add `@EnableCommandKit` to a configuration class |
| Spring MVC (0.4.0+) | [command-spring-web](command-spring-web/README.md) with explicit Spring or the Boot starter | Enable the [HTTP endpoint](#http-contract) and allowlist commands |
| OpenAPI 3.1 (0.6.0+) | [command-spring-openapi](command-spring-openapi/README.md) | Publish the [command contract](docs/guide/openapi.md) |

## Command flow

The bus runs [interceptors and validators](docs/guide/pipeline.md) before calling
one handler. Use `Command<Void>` for a command without a business result.
The optional gateway adds receipts and [retry handling](docs/guide/idempotency.md).
See the [execution and replay sequences](docs/guide/sequences.md).

**Spring proxies.** If `GreetingApplicationService` implements `Greetings` and
uses a JDK proxy, declare `String handle(Greet command)` on `Greetings`.
Keep the interface unannotated. Put `@CommandHandler` and any `@Transactional`
on the public implementation method. A CGLIB class proxy needs an overridable method
on a non-final class. The bus invokes the proxy so transaction advice runs.
[See the proxy example](docs/guide/spring.md#handlers-behind-a-proxy).

## Try it locally

From the repository root with Java 21+ and Maven 3.9+, run the greeting demo,
then start the in-memory HTTP example on port 8080.

```sh
mvn clean verify
java -jar examples/spring-bus/target/spring-bus-*.jar
java -jar examples/spring-demo/target/spring-demo-*-exec.jar
```

## HTTP contract

In a second terminal, submit these three requests in order against a fresh demo.
The key and command type stay fixed while the JSON payload changes.

```sh
register_user() {
    curl -i -sS -w '\n' http://localhost:8080/api/commands \
        -H 'Content-Type: application/json' \
        -d '{"type":"RegisterUser","idempotencyId":"8b4de272-376f-4bbd-a6ce-5adb09de7c47","data":'"$1"'}'
}

register_user '{"name":"Ada","email":"ada@example.org"}'
register_user '{"email":"ada@example.org","name":"Ada"}'
register_user '{"name":"Grace","email":"ada@example.org"}'
```

| Request | Expected response |
| --- | --- |
| First submission | 200, new user ID and `Idempotency-Replayed: false` |
| Reordered fields | 200, same user ID and `Command-Id`, `Idempotency-Replayed: true` |
| Changed name | 409 Conflict, no second execution |

The decoder fingerprints `data` before binding and ignores object field order.
For an optional flag, `{}`, `{"active":null}` and `{"active":false}` remain distinct
even when all three bind to the same default. See [JSON decoding](docs/guide/http.md#json-decoding).

HTTP is opt-in. Enable `commandkit.web.enabled` and allowlist public commands.
From 0.7.0 the default path is `/commands`. The demo adds the `/api` context path.
See [HTTP setup](docs/guide/http.md) and [TypeScript clients](docs/guide/typescript.md).

### Idempotency policy

The gateway defaults to `disabled` without a store and `optional` with one.
Choose `required` to reject unkeyed calls. [Policy and scope](docs/guide/idempotency.md)

## Idempotency boundary

The host [execution store](docs/guide/storage.md) commits the business write,
receipt and result together. The demo loses them on restart.
Try [PostgreSQL](examples/spring-postgresql) for durable replay.

## Further reading

| Guide | What it covers |
| --- | --- |
| <a name="command-authorization"></a>[Command authorization](docs/guide/security.md) | Check access before replaying a stored result. |
| <a name="spring-security"></a>[Spring Security](https://fahrenheit9.github.io/command-kit/dev/guide/security.html#security-setup) | Declare `@CommandAuthorize` on concrete handlers and configure [Boot](command-spring-starter/README.md). |
| <a name="command-context"></a>[Command context](docs/guide/context.md) | Trace root and nested commands. |
| <a name="gateway-audit-050"></a>[Gateway audit](docs/guide/audit.md) | Observe attempts and allowlist audit fields. |
| <a name="observability-050"></a>[Observability](docs/guide/observability.md) | Configure metrics and traces or run the [dashboard demo](docs/guide/postgresql-observability.md). |
| <a name="testing-commands"></a>[Testing commands](docs/guide/testing.md) | Test handlers, retries and [store guarantees](command-store-testkit/README.md). |
| <a name="benchmarks"></a>[Benchmarks](docs/guide/benchmarks.md) | Reproduce the JMH measurements. |

## Documentation and development

Use the [release documentation](https://github.com/fahrenheit9/command-kit/tree/v0.7.0) for the stable API.
The [development guide](https://fahrenheit9.github.io/command-kit/dev/) follows the snapshot.

### Development snapshots

Run `mvn install` at the repository root or [configure the snapshot repository](https://fahrenheit9.github.io/command-kit/dev/guide/installation.html#snapshots).
Use `mvn -U verify` to refresh a cached snapshot.

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-spring-starter</artifactId>
    <version>0.8.0-SNAPSHOT</version>
</dependency>
```

[Architecture decisions](docs/adr/README.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md) · [Changelog](CHANGELOG.md) · [Publishing](RELEASING.md) · [MIT license](LICENSE)
