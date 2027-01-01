# Changelog

## Unreleased — 0.9.0

## 0.8.0

- Rename Command Kit to Writ. [Migrate dependencies, imports, configuration
  and telemetry](docs/guide/migration.md). Spring Web has its own Java package.
  The HTTP contract and stored fingerprint format remain unchanged.

- Remove the four-, six- and seven-argument `CommandGateway` constructors and
  all three `withObservers` overloads. [Move configuration to the builder](docs/guide/idempotency.md#migrate-existing-gateways).
- Remove `NoResult`. [Migrate to `Command<Void>`](docs/guide/http.md#commands-without-results)
  and convert stored acknowledgements before retiring the legacy codec.
  Both removals break source and binary compatibility. Update callers and recompile.
- Document the [supported Java API and classpath decision](docs/adr/0019-java-api-boundaries.md).
  The final comparison before the rename used the seven published 0.7.1 libraries.
  Writ starts a new compatibility baseline after 0.8.0 reaches Central.

## 0.7.1

- Restore the CQRS diagram on the documentation home page.

## 0.7.0

- We plan to release 0.8.0 under the name **Writ**. Version 0.7.0 keeps
  the current Maven coordinates and Java packages. The proposed migration
  requires updating both dependencies and imports, even with Maven relocation.
  See [ADR 0016](docs/adr/0016-rename-to-writ.md) for the proposed mappings.

- Group OpenAPI aliases by canonical command during generation and avoid a
  redundant UTF-8 copy when fingerprinting strings. See the [JMH comparison](docs/guide/benchmarks.md#openapi-and-fingerprint-comparison).

- Add an [optional concurrent rollback check](https://github.com/fahrenheit9/writ/blob/v0.7.1/command-store-testkit/README.md#optional-concurrent-rollback)
  for execution stores. The PostgreSQL example also tests lock timeouts and
  retries after connection loss or a missing commit acknowledgement.

- Apply the Spring `CommandAuthorizer` bean to direct and nested dispatch as well
  as gateway attempts. Review [internal callers and custom gateways](docs/guide/security.md#programmatic-authorization)
  before upgrading.

- Add [opt-in authentication for unannotated Spring handlers](docs/guide/security.md#authentication-default)
  on direct dispatch and before gateway replay. Existing defaults stay unchanged.

- Change the default POST route from `/api/commands` to `/commands`. The demos
  set the servlet context to `/api`, moving user queries to `/api/users`.
  Publish the deployment prefix in OpenAPI and support a runtime Angular base URL.
  See [deployment paths](docs/guide/http.md#deployment-paths).

- Align MVC and OpenAPI on declared result types. HTTP 200 null results now use JSON `null`.
  Deprecate `NoResult` for removal in 0.8.0 in favor of `Command<Void>`.
  Allow business fields named `idempotencyId` and check local handlers independently
  of gateway selection. See [HTTP migration](docs/guide/http.md#migrating-to-0-7-0).

- Mark expected domain rejections with `BusinessFailure` and override submission
  categories with a host classifier. Preserve Jakarta validation when a classifier
  fails or returns null. See the [dashboard impact](docs/guide/observability.md#dashboard-impact-in-0-7-0).

- Log bounded code locations and correlation IDs for unexpected MVC failures.
  Add [opt-in validation feedback](docs/guide/http.md#validation-feedback) and describe it in OpenAPI.

- Add a [gateway builder](docs/guide/idempotency.md#migrate-existing-gateways) and typed Spring Boot idempotency settings.
  Deprecate the four-, six- and seven-argument gateway constructors and all
  `withObservers` overloads for removal in 0.8.0.

- Replace Lombok-generated loggers with explicit SLF4J loggers in command-spring and the MVC example.

- Compare all seven libraries against their published 0.6.0 JARs in the
  [non-blocking API advisory](CONTRIBUTING.md#public-api-advisory).

## 0.6.0

- Add a [non-blocking Java API comparison](CONTRIBUTING.md#public-api-advisory)
  against 0.5.0. Direct callers of removed `CommandController` exception handlers
  need to [migrate to MVC advice](https://github.com/fahrenheit9/writ/blob/v0.7.1/command-spring-web/README.md#migration-from-05x).

- Archive guides and Javadoc with each GitHub Release. Switch between stable,
  development and earlier guides while preserving the current page when available.

- Add a [Spring Modulith example](examples/spring-modulith) with typed writes, query services, module verification and transactional outbox rollback.

- Publish aggregate Javadoc with the site and verify the Maven and Gradle quick starts.
  Add a PostgreSQL walkthrough for replay, concurrency and recovery.

- Add [command-store-testkit](https://github.com/fahrenheit9/writ/blob/v0.7.1/command-store-testkit/README.md) for reusable execution
  store checks covering replay, conflicts, concurrency, rollback, scoped keys
  and optional cleanup. The `command-test` helpers remain independent of JUnit.

- Add a [TypeScript and Angular example](docs/guide/typescript.md) with generated command classes, typed results and retry options.

- Add the optional `command-spring-openapi` module with Swagger Core 3.
  Publish an opt-in [OpenAPI 3.1 document](docs/guide/openapi.md) for registered
  HTTP commands, versions, aliases, typed results and problem responses.

- Register versioned HTTP names and explicit aliases with `CommandTypeRegistry.builder()`.
  Aliases share a canonical replay identity. Existing map keys remain independent.
  See [migration and deprecation](docs/guide/http.md#migrating-existing-clients).

- Return safe RFC 9457 problems from the opt-in MVC endpoint. Jakarta and
  command validation failures default to HTTP 400. Host advice can override
  individual mappings. JSON string results are now quoted and escaped.
- Reject null, global or invalid host scopes before store access with
  `IllegalStateException` (HTTP 500). Client key policy violations remain HTTP 400.
  See [migration from 0.5.x](https://github.com/fahrenheit9/writ/blob/v0.7.1/command-spring-web/README.md#migration-from-05x).

## 0.5.0

- Add opt-in JMH benchmarks and a reproducible Steam Deck baseline for the
  command pipeline, telemetry and execution stores.
- Run the PostgreSQL demo with an optional Compose stack, a provisioned Grafana
  dashboard and a live check for execution, replay, conflict and validation failure.
- Add opt-in Micrometer observations for gateway submissions, executions and
  Spring validation. The logging interceptor now emits a single structured
  outcome per execution. Update parsers that relied on the previous messages.
  Spring gateways classify Jakarta constraint violations as validation failures.
- Observe gateway attempts, replays and failures with `CommandObserver`. Customize
  failure categories with `CommandFailureClassifier`. Command fields stay private
  unless explicitly selected by a host `CommandAuditExtractor`. Existing gateways keep their
  behavior without observers. No storage migration is required.

## 0.4.0

- Fail at startup when a detectable lazy handler would be missing from the frozen Spring registry.
- Split the documentation into searchable VitePress guides and preserve existing bookmarks.
- Review existing Spring Security beans when upgrading. The default scanner now
  applies [role hierarchies, role prefixes and permission evaluators](https://github.com/fahrenheit9/writ/blob/v0.7.1/command-spring/README.md#customize-command-expressions)
  to `@CommandAuthorize` on direct dispatch and before replay lookup.
- **HTTP dependency change** — Add [command-spring-web](https://github.com/fahrenheit9/writ/blob/v0.7.1/command-spring-web/README.md)
  for MVC and Jackson decoding. The Boot starter configures HTTP when the web
  module is present and the endpoint is enabled. Java imports and the HTTP
  contract remain unchanged. Local Spring and Boot users need no changes.
- Remove Spring Boot parent inheritance from the Maven build. Only Spring integrations
  and Spring examples import the Boot BOM. Builds inheriting `command-kit-parent` directly must now configure
  any Boot defaults they rely on.

## 0.3.0

- Add [command-test](https://github.com/fahrenheit9/writ/blob/v0.7.1/command-test/README.md) with a recording bus and a scoped in-memory execution store for tests. Existing APIs are unchanged.
- Add a [PostgreSQL example](examples/spring-postgresql/README.md) using Spring Boot, Flyway and generated jOOQ classes
  with scoped reservations, versioned result formats, application-owned migrations
  and bounded cleanup. The optional `postgresql` profile runs integration tests in containers.
- Clarify [keyed execution and rollback guarantees](docs/adr/0014-execution-guarantees.md)
  and verify Spring transaction participation. The store API is unchanged.

## 0.2.0

- Redact retry keys in diagnostic strings, including receipts. Execution
  diagnostics show only the command ID and replay flag. Use the typed
  accessors for storage. See [safe logging](https://github.com/fahrenheit9/writ/blob/v0.7.1/command-core/README.md#safe-logging).
- Replace `CommandSubmission.payload()` with a versioned `CommandFingerprint`.
  HTTP retries compare submitted data including write-only properties.
  Configure HMAC for sensitive inputs. [Migrate stores and old keys](docs/adr/0013-command-fingerprints.md#consequences-and-migration)
  before upgrading.
- Delegate required HTTP command fields to validators. Review existing commands
  for missing constraints before upgrading. An empty payload object can now
  reach the handler. See [property semantics](https://github.com/fahrenheit9/writ/blob/v0.7.1/command-spring/README.md#required-and-optional-properties).
- Preserve decimal precision and scale in HTTP commands and replay fingerprints.
  Reject unknown envelope fields, duplicate keys and implicit conversion of
  strings or floating-point numbers to integers.
- Keep dispatch-only bus decorators independent of authorization. Spring
  checks handler access before replay even through nested decorators.
  Manual gateways with storage now require an explicit `CommandAuthorizer`.
  See the [migration guide](https://github.com/fahrenheit9/writ/blob/v0.7.1/command-spring/README.md#decorating-a-protected-bus).
- Allow interceptors to narrow type matches with an optional command context
  predicate. Existing type-only interceptors keep their selection and order.
- Authorize gateway submissions before retry lookup and enforce optional
  Spring Security `@CommandAuthorize` rules on direct dispatch and replay.
- Add opt-in principal scopes and warn about global keys with Spring Security.
- Support one optional `CommandMetadataProvider` to capture host attributes
  once per root command before retry lookup, including on replay.
- Propagate immutable host-defined attributes through synchronous dispatch,
  nested calls and store lookup.
- Accept and return a correlation UUID on MVC success while preserving original
  execution receipts on replay.
- Keep retry keys global by default and support host-defined isolation
  through a no-argument scope resolver and a scope-aware store.
- Preserve dispatch advice and the execution ID through JDK and class proxies.
  Call scoped stores through the same transactional entry point for all scopes.
- Reject reentrant use of an in-progress retry key in the demo store.
- Move the Spring modules to Boot 4.2 and Jackson 3.
- Require `@CommandHandler` and any `@CommandAuthorize` directly on concrete
  service methods. Move annotations off interfaces and base declarations
  before upgrading. Generic JDK proxy signatures remain supported.
- Reject final handler methods that class proxies cannot advise.
- Warn at startup when an HTTP command lacks a local handler. Improve starter diagnostics and IDE metadata.
- Missing handlers now raise `CommandHandlerNotFoundException` instead of `IllegalArgumentException`
  at dispatch. The MVC endpoint returns an empty HTTP 500 response for this failure.

## 0.1.0

- Introduce a JDK-only command bus with a fluent builder for typed and void handlers.
- Discover Spring handlers through their final proxies with `@EnableCommandKit`.
- Add a Spring Boot starter with a local bus by default and opt-in MVC endpoints.
- Run Jakarta validation before custom validators and infer concrete Spring validator types.
- Share the command registry and strict JSON decoder between direct and idempotent HTTP dispatch.
- Support mixed result types in one gateway with host-owned receipt and result persistence.
- Include three executable examples, a documentation site and verification and release workflows.
