# Command Kit

[![Maven Central](https://img.shields.io/maven-central/v/ovh.fahrenheit.commandkit/command-core?style=flat)](https://central.sonatype.com/artifact/ovh.fahrenheit.commandkit/command-core)
[![Published snapshot](https://img.shields.io/badge/dynamic/xml?url=https%3A%2F%2Fcentral.sonatype.com%2Frepository%2Fmaven-snapshots%2Fovh%2Ffahrenheit%2Fcommandkit%2Fcommand-spring-starter%2Fmaven-metadata.xml&query=%2Fmetadata%2Fversioning%2Fversions%2Fversion%5Blast%28%29%5D&label=Snapshot&color=1d4ed8&style=flat)](#development-snapshots)
[![Verify](https://img.shields.io/github/actions/workflow/status/fahrenheit9/command-kit/ci.yml?branch=main&label=Verify&style=flat)](https://github.com/fahrenheit9/command-kit/actions/workflows/ci.yml)
[![Line coverage](https://img.shields.io/endpoint?url=https%3A%2F%2Ffahrenheit9.github.io%2Fcommand-kit%2Fcoverage%2Fbadge.json&style=flat)](https://fahrenheit9.github.io/command-kit/coverage/)
[![API compatibility](https://img.shields.io/endpoint?url=https%3A%2F%2Ffahrenheit9.github.io%2Fcommand-kit%2Fcompatibility%2Fbadge.json&style=flat)](https://fahrenheit9.github.io/command-kit/compatibility/)
[![License](https://img.shields.io/badge/license-MIT-blue.svg?style=flat)](LICENSE)

**A synchronous, type-safe Java command bus for the write side of CQRS.**
Use Command Kit with Java 21+, Spring Framework or Spring Boot. HTTP is opt-in.

[Documentation](https://fahrenheit9.github.io/command-kit/) · [Javadoc](https://fahrenheit9.github.io/command-kit/javadoc/) · [API compatibility](https://fahrenheit9.github.io/command-kit/compatibility/) · [Quick start](#quick-start) · [Spring Security](#spring-security) · [Command flow](#command-flow) · [Examples](#try-it-locally) · [Boot settings](command-spring-starter/README.md) · [Releases](https://github.com/fahrenheit9/command-kit/releases) · [Changelog](CHANGELOG.md)

## CQRS without prescribing your read side

Command Kit handles writes in Command Query Responsibility Segregation (CQRS).
Configure **validation** on the command bus.
For **idempotency**, add a command gateway and supply an execution store.
The gateway checks **authorization** before looking up a previous result by key.

Keep your existing query services. Reads and writes can run locally or use any transport.
Distinct models can share a data source or use separate ones. You don't need a query bus or event sourcing.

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

In the [Spring Modulith example](examples/spring-modulith),
`bus.dispatch(new CreateUserCommand("Ada"))` returns the new user ID.
The application then calls `users.findById(id)` directly on its query service.
Both paths share one database.

## Choose your integration

| Application | Maven artifact | How to start |
| --- | --- | --- |
| Spring Boot 4.2 | [command-spring-starter](command-spring-starter/README.md) | Inject `CommandBus` |
| Plain Java | [command-core](command-core/README.md) | Build a bus with `CommandBus.builder()` |
| Unit tests (0.3.0+) | [command-test](command-test/README.md) | Record commands or test gateway retries with Maven test scope |
| Store conformance (0.6.0+) | [command-store-testkit](command-store-testkit/README.md) | Run inherited JUnit Jupiter tests against a host store |
| Spring with explicit wiring | [command-spring](command-spring/README.md) | Add `@EnableCommandKit` to a configuration class |
| Spring MVC (0.4.0+) | [command-spring-web](command-spring-web/README.md) with explicit Spring or the Boot starter | Enable the [HTTP endpoint](#http-contract) and allowlist commands |
| OpenAPI 3.1 (0.6.0+) | [command-spring-openapi](command-spring-openapi/README.md) | Publish the [command contract](docs/guide/openapi.md) |

### Stable release

Add the [Spring Boot starter](https://central.sonatype.com/artifact/ovh.fahrenheit.commandkit/command-spring-starter/0.6.0)
to your Maven dependencies. For plain Java, use `command-core` instead.

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-spring-starter</artifactId>
    <version>0.6.0</version>
</dependency>
```

See the [release documentation](https://github.com/fahrenheit9/command-kit/tree/v0.6.0)
for the released API. The latest [development examples](https://github.com/fahrenheit9/command-kit/blob/main/README.md#development-snapshots) follow `main`.

### Development snapshots

For local development, run `mvn install` from the repository root. To use the
[published snapshot](https://central.sonatype.com/repository/maven-snapshots/ovh/fahrenheit/commandkit/command-spring-starter/maven-metadata.xml) instead, add this repository to your application's POM.

```xml
<repositories>
    <repository>
        <id>central-snapshots</id>
        <url>https://central.sonatype.com/repository/maven-snapshots/</url>
        <releases><enabled>false</enabled></releases>
        <snapshots><enabled>true</enabled></snapshots>
    </repository>
</repositories>
```

Add the dependency below, changing the artifact ID to match the table.
Run `mvn -U verify` to refresh a cached snapshot. The snapshot badge reads the
starter metadata and may be unavailable after a snapshot expires.

```xml
<dependency>
    <groupId>ovh.fahrenheit.commandkit</groupId>
    <artifactId>command-spring-starter</artifactId>
    <version>0.7.0-SNAPSHOT</version>
</dependency>
```

## Quick start

Define a command with its business result type. The command carries only the payload.

```java
public record Greet(String name) implements Command<String> {
}
```

With **Spring Boot**, place an eager singleton service in your application package.

```java
@Service
public class GreetingApplicationService {

    @CommandHandler
    public String handle(Greet command) {
        return "Hello, " + command.name() + "!";
    }
}
```

The scanner checks public method signatures and rejects duplicate handlers at startup.
One application service can handle several commands. For a command without a business
result, use `Command<Void>` and a `void` handler. A local bus needs no controller,
JSON registry, server, retry key or database.

Inject `CommandBus` and call `String greeting = bus.dispatch(new Greet("Ada"));`.
See the [runnable Spring Boot example](examples/spring-bus) and [startup requirements](command-spring/README.md#handler-initialization).

With **plain Java**, register a function and dispatch the command.

```java
var bus = CommandBus.builder()
        .register(Greet.class, command -> "Hello, " + command.name() + "!")
        .build();

String greeting = bus.dispatch(new Greet("Ada"));
```

## Try it locally

Run from the root with Java 21+ and Maven 3.9+. The first two programs print
`Hello, Ada!` and exit. The last starts the HTTP example on port 8080.

```sh
mvn clean verify
java -jar examples/spring-bus/target/spring-bus-*.jar
java -cp "examples/plain-java/target/classes:command-core/target/classes" ovh.fahrenheit.commandkit.plain.PlainJavaDemo
java -jar examples/spring-demo/target/spring-demo-*-exec.jar
```

See [Spring Boot without Web](examples/spring-bus), [Spring Modulith and CQRS](examples/spring-modulith), [plain Java](examples/plain-java)
and [Spring MVC with retries](examples/spring-demo). To replay across restarts, follow
the [PostgreSQL setup](examples/spring-postgresql/README.md#run-the-application).
Both HTTP examples use port 8080 by default. Run one at a time.
On Windows use `;` between classpath entries.

```sh
curl -i -X POST http://localhost:8080/api/commands \
  -H 'Content-Type: application/json' \
  -d '{"type":"CreateUser","data":{"name":"Ada"},"idempotencyId":"8b4de272-376f-4bbd-a6ce-5adb09de7c47"}'
```

Repeat this request to get the same user ID and the same `Command-Id`. Only
`Idempotency-Replayed` changes from `false` to `true`. Change the name while
keeping the key to receive HTTP 409. Omit the key to create a new user on each
request. The demo clears its users and replay history on restart.

## Command flow

[Explore sequence diagrams for execution, retries, conflicts and failures](https://fahrenheit9.github.io/command-kit/guide/sequences.html).

```mermaid
flowchart TD
    http["POST /api/commands"] --> controller["CommandController"]
    controller --> decode["CommandDecoder · allowlist and strict JSON"]
    decode --> gateway["CommandGateway"]
    gateway --> access{"Command authorized?"}
    access -->|No| denied["401 or 403 for Spring command rules"]
    access -->|Yes| policy{"Key allowed by policy?"}
    policy -->|No| bad["400 Bad Request"]
    policy -->|Yes| key{"idempotencyId present?"}
    key -->|No| bus["CommandBus"]
    key -->|Yes| store{"CommandExecutionStore"}
    store -->|Same key, different input| conflict["409 Conflict"]
    store -->|Same key and input| replay["Load original receipt and result"]
    store -->|New key| reserve["Reserve key in host transaction"]
    reserve --> bus
    bus --> interceptors["Interceptors"]
    interceptors --> constraints["Jakarta constraints when available"]
    constraints --> validators["Custom validators"]
    validators --> handler["Application service · @CommandHandler"]
    handler --> keyed{"Keyed execution?"}
    keyed -->|Yes| commit["Commit business changes, receipt and result"]
    keyed -->|No| response["200 business result or 204 no content"]
    commit --> response
    replay --> response
```

The diagram follows successful dispatch and the retry decisions. A validation
failure skips the handler. On a failed keyed execution the host rolls back the
reservation and business writes. Local callers can start at `CommandGateway`
or dispatch directly through `CommandBus` when they do not need a retry policy.

## Command authorization

Declare `@CommandHandler` and any `@CommandAuthorize` directly on the concrete
service method. Annotating an interface or a base declaration inherited by a bean
fails startup. JDK proxy interfaces can still expose unannotated signatures.

The default Spring scanner checks handler rules before interceptors on direct
dispatch and before storage on gateway calls. By default, unannotated handlers inherit
the application's access policy. For a JDK-only bus, see
[plain Java authorization](command-core/README.md#authorize-submissions).

## Spring Security

For [programmatic authorization](docs/guide/security.md#programmatic-authorization),
register a `CommandAuthorizer` bean. From 0.7.0 the Spring scanner checks it on
direct and nested dispatch as well as default gateway submissions, including
replays. This works without Spring Security. The host identifies the caller.

Add `spring-boot-starter-security` for Boot or `spring-security-core` for
explicit Spring. The host authenticates the caller. A protected handler
requires an authenticated user and a rule that evaluates to true.

```java
@CommandHandler
@CommandAuthorize("hasAuthority('GREET')")
public String handle(Greet command) {
    return "Hello, " + command.name() + "!";
}
```

From 0.7.0, set `commandkit.security.require-authentication=true` to require a
signed-in caller for every unannotated Spring handler, including internal commands.
The default is `false`. Explicit rules and host gateway checks still apply before
replay. See [authentication defaults](docs/guide/security.md#authentication-default).

Starting with 0.4.0, command rules use the application's Spring Security beans.

| Bean | Example | Default without the bean |
| --- | --- | --- |
| `RoleHierarchy` | Let administrators inherit the manager role | Direct authorities only |
| `GrantedAuthorityDefaults` | Map `hasRole('MANAGER')` to `APP_MANAGER` | Prefix `ROLE_` |
| `PermissionEvaluator` | Check `hasPermission(#command.documentId, 'Document', 'EDIT')` | Returns false |

The default gateway checks current permissions on every retry. If a manager
loses edit access, the MVC endpoint returns HTTP 403 before reading the saved
result. An unauthenticated request reaching a protected handler gets HTTP 401.

See the [Security & Authorization guide](https://fahrenheit9.github.io/command-kit/guide/security.html)
for a complete example, [bean configuration](command-spring/README.md#customize-command-expressions)
and [retry isolation by principal](command-spring-starter/README.md#spring-security).

## Command context

A handler, validator, interceptor or execution store can read
`CommandContext.current()` during a synchronous call. The payload and handler
signature stay unchanged. Each nested command gets its own server ID, shares
the operation's correlation UUID and records the immediate parent's command ID.
To attach the current pod or authenticated user, register one optional
[`CommandMetadataProvider` bean](command-spring-starter/README.md#provide-command-metadata).
It runs once per root command, including replay attempts.
See [context and trusted metadata](command-core/README.md#command-context)
for host integration, replay semantics and thread boundaries.

## Gateway audit (0.5.0+)

Register a `CommandObserver` bean with Spring Boot or use
`CommandGateway.builder(bus).observer(observer).build()` in plain Java.
Command fields stay private by default. A host `CommandAuditExtractor` can
[allow specific fields](docs/guide/audit.md#allow-specific-command-fields) after authorization.
Each submission has a fresh attempt ID, including retries served from storage.
A returned result can still roll back. Record committed effects in the host transaction.
After authorization, an unrecognized runtime failure defaults to `INFRASTRUCTURE`.
From 0.7.0, mark expected domain exceptions with `BusinessFailure` or map them
with a `CommandFailureClassifier`. The classifier has the final say for observers
and the `commandkit.submission` outcome. HTTP mappings stay independent.
See [failure classification and examples](docs/guide/audit.md#classify-failures).

## Observability (0.5.0+)

Set `commandkit.observation.enabled=true` to use your Spring Boot application's
Micrometer observation registry for metrics and traces. Enable structured
execution logs separately with `commandkit.logging.enabled=true`. A replay adds
a submission without repeating the execution. See [metrics, traces and logs](docs/guide/observability.md).

[Run the PostgreSQL observability demo](examples/spring-postgresql/README.md#local-observability-stack)
with Grafana, Prometheus, Tempo and the OpenTelemetry Collector.

## HTTP contract

From 0.4.0, add [command-spring-web](command-spring-web/README.md) at the same
version as the other Command Kit modules. Existing HTTP imports stay the same.
For Boot, keep `spring-boot-starter-webmvc` and the [Command Kit starter](command-spring-starter/README.md).
Set `commandkit.web.enabled=true` for Boot. For explicit Spring MVC, use
[@EnableCommandKitWeb](command-spring/README.md#spring-mvc). Supply a
`CommandTypeRegistry` bean to allowlist external names. Handler discovery alone
does not publish commands. From 0.7.0 the default route is `POST /commands`.
The demos set `server.servlet.context-path=/api`, making the public route
`POST /api/commands`. See [route migration](docs/guide/http.md#deployment-paths).
Starting in 0.6.0, [version public names and declare aliases](docs/guide/http.md#public-names-versions-and-aliases)
without changing the envelope.
Add `command-spring-openapi` and set `commandkit.web.openapi.enabled=true` to publish the [OpenAPI 3.1 contract](docs/guide/openapi.md)
at `GET /commands/openapi.json` for a root deployment.
See [TypeScript integration with Angular](docs/guide/typescript.md) to generate command classes and infer results.

```json
{
  "type": "CreateUser",
  "data": { "name": "Ada" },
  "idempotencyId": "8b4de272-376f-4bbd-a6ce-5adb09de7c47"
}
```

A successful creation returns the business `UserId` directly. An example first response follows.

```http
HTTP/1.1 200 OK
Content-Type: application/json
Cache-Control: no-store
Command-Id: 7aa7a496-97b0-41f0-b545-28250281ef68
Correlation-Id: 6d299bad-0ea7-412e-a534-ffc1a810cd72
Idempotency-Replayed: false

{"value":"7ff212b6-dd4a-45b4-bdf7-a4624b44f662"}
```

Use `Command<Void>` for HTTP 204 with the same headers and an empty body.
From 0.7.0, `Command<NoResult>` is deprecated and retains HTTP 204 until removal
in 0.8.0. Other result types use HTTP 200, including the JSON literal `null`.
Only the envelope's `idempotencyId` controls retries. A field with that name in
`data` belongs to the application. See the [0.7.0 migration guide](docs/guide/http.md#migrating-to-0-7-0).

Send an optional `Correlation-Id` header with one canonical UUID. The server
generates one when omitted. Invalid or repeated values return HTTP 400.
On replay, `Command-Id` identifies the original execution and `Correlation-Id`
identifies the current operation. Correlation is untrusted and has no effect
on idempotency or authorization.

Use the exact envelope names `type`, `data` and optional `idempotencyId`.
Unknown fields such as `idempotencyID` and duplicate JSON keys return HTTP 400.
Integer fields require JSON integers. Fields declared as `BigDecimal` retain
decimal precision and scale, including the trailing zero in `1.10`.

The decoder accepts an empty `data` object and omitted or null command fields.
Enforce required values with a `CommandValidator` or Jakarta Validation.
Without a validator, incomplete commands can reach the handler.
See [property semantics and rolling updates](command-spring/README.md#required-and-optional-properties).

An unknown public type returns HTTP 400. If a valid, allowlisted command
reaches dispatch without a handler, the endpoint returns HTTP 500.
The default Spring scanner warns at startup for each such class.

Starting in 0.6.0, MVC errors use RFC 9457 `application/problem+json`.
Input validation returns 400 by default. JSON string results include quotes.
From 0.7.0, set `commandkit.web.validation-details=true` to opt into
[public validation codes](docs/guide/http.md#validation-feedback).
Unexpected HTTP 500 responses produce a server diagnostic even with command logging disabled.
See [migration and host overrides](command-spring-web/README.md#migration-from-05x).

A replay returns the original business result, even if the underlying state has since changed.

### Idempotency policy

| `commandkit.idempotency.policy` | Key omitted | Valid UUID supplied |
| --- | --- | --- |
| `disabled` | Dispatch | 400 |
| `optional` | Dispatch | Execute once or replay |
| `required` | 400 | Execute once or replay |

The gateway defaults to `disabled` without a store and `optional` with one.
Explicit `optional` or `required` needs a `CommandExecutionStore` at startup.
Omit the field for an unkeyed call. A null, blank or malformed key returns 400.
Use `required` when callers must provide a retry key.

From 0.7.0, use `CommandGateway.builder(bus).build()` for local calls. For retries,
add `.authorizer(authorizer).executionStore(store)` before `.build()`.
See the [gateway examples](docs/guide/idempotency.md) for both setups.

## Testing commands

Add [command-test](command-test/README.md) with Maven scope `test` and the same
version as `command-core` (0.3.0 or later, including the 0.3.0 development snapshot).
Use `RecordingCommandBus` to check which commands a caller sends and simulate
results or exceptions. Use `InMemoryCommandExecutionStore` with a gateway to
test scoped retries and conflicts. Neither helper requires Spring.

For a host execution store, add [command-store-testkit](command-store-testkit/README.md)
in test scope. Extend `ExecutionStoreContract` or `ScopedExecutionStoreContract`
to check replay, conflicts, rollback and competing requests.

The [registration test](examples/spring-demo/src/test/java/ovh/fahrenheit/commandkit/example/RegistrationReplayTest.java)
uses a real handler. The [fingerprint test](examples/spring-postgresql/src/test/java/ovh/fahrenheit/commandkit/example/postgresql/PostgresDemoTest.java)
uses both helpers without a database. To verify transaction boundaries and
concurrent reservations against PostgreSQL, run the following command with a
Docker-compatible runtime.

```sh
mvn -Ppostgresql -pl examples/spring-postgresql -am verify
```

## Idempotency boundary

The [PostgreSQL example](examples/spring-postgresql/README.md) implements
`ScopedCommandExecutionStore` using Spring Boot, Flyway and generated jOOQ classes.
Adapt its schema and codecs to your application. The published libraries
do not include the example, migrations or jOOQ.

Keep the domain ID, server-generated `CommandId` and client-supplied `IdempotencyKey`
separate. The host compares the type and versioned input fingerprint and commits the
business changes, receipt and typed result atomically. Concurrent retries
must converge on the first successful execution.

The HTTP decoder fingerprints the submitted `data` before binding it to Java.
Object order and formatting are ignored. Array order, decimal scale, explicit
nulls and write-only fields matter. The default SHA-256 digest permits offline
guessing. [Configure HMAC](command-spring/README.md#protect-sensitive-inputs)
for sensitive commands. Keep input JSON and command objects out of replay storage.

Retry keys are global by default. To isolate callers, register a
[scope resolver](command-spring-starter/README.md#isolate-retry-keys)
and a `ScopedCommandExecutionStore`. The resolver reads trusted host data.
A failed resolution stops the request before lookup or execution.

Authenticate and authorize **before** replay lookup. Replays bypass bus interceptors,
validators and handlers. Protect stored results, define retention and use an outbox
for external effects. The [in-memory example](examples/spring-demo) demonstrates
the contract in one process and provides no durable transaction.

See [validation, interception and testing](command-spring/README.md) and the
[framework-free builder and store contract](command-core/README.md).

## Benchmarks

[Run the optional JMH suites](benchmarks/README.md) or inspect the
[Steam Deck baseline](docs/guide/benchmarks.md) for dispatch, validation,
interceptors, instrumentation and separate storage measurements.

## Documentation and development

[Build with Maven or Gradle](docs/guide/installation.md) and [try PostgreSQL retries](docs/guide/postgresql.md).

- [Architecture decision records](docs/adr/README.md)
- [Documentation website source](docs/index.md): overview, integration, lifecycle and boundaries.
- [Core API](command-core/README.md) and [Spring integration](command-spring/README.md).
- [Publishing to Maven Central and GitHub Pages](RELEASING.md).
- [Contributing](CONTRIBUTING.md), [security](SECURITY.md), [changelog](CHANGELOG.md).

The [documentation site](https://fahrenheit9.github.io/command-kit/) serves the latest stable guide
once 0.6.0 ships. Use the version menu for archived releases or the
[development guide](https://fahrenheit9.github.io/command-kit/dev/) for main and snapshot installation.

[Build and preview the documentation locally](CONTRIBUTING.md#documentation).
CI tests Java 21 and 25. No external database or broker is needed.

Licensed under [MIT](LICENSE).
