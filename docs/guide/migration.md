# From Command Kit 0.7.x to Writ 0.8.0

Upgrade the whole application together. The Java package change breaks both
source and binary compatibility. Recompile libraries that expose commands in
their signatures, then rebuild the application. Keep the 0.7.x artifacts for
a rollback. Avoid mixing the two generations of command types.

## Dependencies

Replace group `ovh.fahrenheit.commandkit` with `ovh.fahrenheit.writ`.
Use the same Writ version throughout the build.

| Command Kit | Writ |
| --- | --- |
| `command-kit-parent` | `writ-parent` |
| `command-core` | `writ-core` |
| `command-test` | `writ-test` |
| `command-store-testkit` | `writ-store-testkit` |
| `command-spring` | `writ-spring` |
| `command-spring-web` | `writ-spring-web` |
| `command-spring-openapi` | `writ-spring-openapi` |
| `command-spring-starter` | `writ-spring-boot-starter` |

For Maven, replace the dependency with the following entry.

```xml
<dependency>
    <groupId>ovh.fahrenheit.writ</groupId>
    <artifactId>writ-spring-boot-starter</artifactId>
    <version>__STABLE__</version>
</dependency>
```

For Gradle Kotlin DSL, use `implementation("ovh.fahrenheit.writ:writ-spring-boot-starter:__STABLE__")`.
The 0.8.0 release includes relocation POMs at the old coordinates for dependency
resolution. They cannot rewrite imports or upgrade a project pinned to 0.7.x.
Change parent references, dependency constraints and lock files explicitly.

## Java and Spring

Run these replacements in order on application sources, test fixtures,
component scan roots, reflection configuration and service descriptors.
Keep historical database migrations intact.

1. Replace `ovh.fahrenheit.commandkit.spring.` with `ovh.fahrenheit.writ.spring.`.
   Move the MVC types below into the additional `web` subpackage.
2. Replace remaining `ovh.fahrenheit.commandkit.` prefixes with `ovh.fahrenheit.writ.`.
3. Rename the classes below. Replace wildcard imports with explicit imports.
4. Clean stale classes and regenerate Spring metadata and native image hints.

| Old type | New type |
| --- | --- |
| `@EnableCommandKit` | `@EnableWrit` |
| `@EnableCommandKitWeb` | `@EnableWritWeb` in `spring.web` |
| `CommandKitAutoConfiguration` | `WritAutoConfiguration` |
| `CommandKitWebAutoConfiguration` | `WritWebAutoConfiguration` |
| `CommandKitProperties` | `WritProperties` (internal Boot binding) |

The `ovh.fahrenheit.writ.spring.web` package contains `EnableWritWeb`,
`CommandController`, `CommandDecoder`, `CommandEnvelope`, `CommandHttpAdvice`,
`CommandTypeRegistry`, `CommandValidationCodeMapper` and `ValidationFeedback`.
OpenAPI stays in `spring.openapi`. Handler annotations keep their names.

Replace removed gateway constructors and `withObservers` with the
[gateway builder](./idempotency#migrate-existing-gateways). Replace
`Command<NoResult>` with [Command&lt;Void&gt;](./http#commands-without-results).

## Settings and monitoring

Replace the prefix `commandkit.` with `writ.`, including environment variables
such as `COMMANDKIT_WEB_ENABLED` → `WRIT_WEB_ENABLED`. During 0.8.x a missing
setting falls back to its old name with a startup warning. An explicit new
value wins per key, including `false`. Remove the old settings before the next
minor upgrade. Review security and idempotency settings before rollout.

| Old observation | New observation |
| --- | --- |
| `commandkit.submission` | `writ.submission` |
| `commandkit.execution` | `writ.execution` |
| `commandkit.validation` | `writ.validation` |

Update dashboards, alerts, recording rules and trace filters before rollout.
Prometheus uses underscores, for example `writ_submission_seconds_count`.
During a rolling upgrade, include both metric prefixes in queries until the
last old instance has drained. Writ emits only the new names.

## Verify replay before rollout

Preserve command aliases, HTTP paths, payloads, scopes and the v1 fingerprint
format. Keep the existing execution table. Migrate legacy acknowledgements
as described in the [PostgreSQL example](https://github.com/fahrenheit9/writ/tree/main/examples/spring-postgresql#register-the-store).
Check any host codec that persists fully qualified Java names separately.

Submit a keyed command on 0.7.x, upgrade against the same database, then
resubmit the identical payload and key. Expect the original command ID,
`Idempotency-Replayed: true`, the original outcome and a single business write.
Compare the generated OpenAPI document and regenerate clients only if your
application contract changed.
