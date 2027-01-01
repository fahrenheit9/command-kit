# ADR 0016 — Rename the project to Writ

**Status** · Accepted

## Context

"Command Kit" describes the domain but not what sets the library apart. The
name is generic and hard to search for. Unrelated projects already use the
same name, including a Discord command framework published as `commandkit`.

The distinctive features are typed write-side commands and retry-safe execution:
idempotency keys, replay of the original result and authorization before replay.

The project is still in 0.x. A rename is cheaper now than after 1.0.

## Decision

Rename the project to **Writ**. A writ is a formal written order, and the
name also evokes the write side of CQRS. It is short, easy to pronounce
and fits the command vocabulary.

Change only the brand and the names derived from it. Keep the domain
vocabulary: `Command`, `CommandBus`, `CommandGateway`, `@CommandHandler`,
`@CommandAuthorize` and the other `Command*` types keep their names.

### Maven coordinates

The group stays inside the verified `ovh.fahrenheit` Central namespace.

| Current | New |
| --- | --- |
| `ovh.fahrenheit.commandkit` | `ovh.fahrenheit.writ` |
| `command-kit-parent` | `writ-parent` |
| `command-core` | `writ-core` |
| `command-test` | `writ-test` |
| `command-store-testkit` | `writ-store-testkit` |
| `command-spring` | `writ-spring` |
| `command-spring-web` | `writ-spring-web` |
| `command-spring-openapi` | `writ-spring-openapi` |
| `command-spring-starter` | `writ-spring-boot-starter` |

The starter follows the `<name>-spring-boot-starter` convention for third-party starters.

### Java packages and types

| Current | New |
| --- | --- |
| `ovh.fahrenheit.commandkit.*` | `ovh.fahrenheit.writ.*` |
| `@EnableCommandKit` | `@EnableWrit` |
| `@EnableCommandKitWeb` | `@EnableWritWeb` |
| `CommandKitAutoConfiguration` | `WritAutoConfiguration` |
| `CommandKitWebAutoConfiguration` | `WritWebAutoConfiguration` |
| `CommandKitProperties` | `WritProperties` |

The Spring Web adapter owns `ovh.fahrenheit.writ.spring.web` and its own
`internal` package, as decided in [ADR 0019](0019-java-api-boundaries.md).
The other Spring adapter keeps `ovh.fahrenheit.writ.spring`.

### Configuration and telemetry

| Current | New |
| --- | --- |
| `commandkit.*` properties | `writ.*` properties |
| `commandkit.submission` observation | `writ.submission` |
| `commandkit.execution` observation | `writ.execution` |
| `commandkit.validation` observation | `writ.validation` |

### Unchanged contracts

The HTTP contract does not change. The envelope (`type`, `data`, `idempotencyId`),
the `Command-Id`, `Correlation-Id` and `Idempotency-Replayed` headers, the
problem responses and the OpenAPI document stay the same.

Stored data does not change. Fingerprints keep their `v1:` format and
existing execution stores keep replaying their entries.

### Repository and documentation

- Rename the GitHub repository from `command-kit` to `writ`. GitHub redirects
  the old URLs.
- Publish the documentation site under `/writ/` and update `DOCS_BASE`,
  badges, Javadoc links and the links to ADRs in Javadoc comments.
- Keep the ADR history as written. Earlier records keep the name "Command Kit".

## Preconditions

Confirm before implementation:

1. `ovh.fahrenheit.writ` and the new artifact IDs are free on Maven Central.
2. No established Java or Spring library already uses the name Writ.
3. The `fahrenheit9/writ` repository name is available.

If a check fails, choose another name and update this record.

## Migration

1. Release a final 0.x version under the current coordinates. Announce the
   rename in its changelog and README.
2. Release the next version under the new coordinates and packages.
3. Publish Maven relocation POMs for the old artifact IDs. They point builds
   to the new coordinates, but source imports still need updating.
4. During one minor version, read `commandkit.*` properties when the matching
   `writ.*` property is absent, and log a deprecation warning.
5. Publish a migration guide with the coordinate, package, annotation,
   property and observation mappings, and a search-and-replace recipe.

## Consequences

Every user must update their dependencies, imports, annotations and
configuration. The compiler reports missed imports. The property fallback
avoids silent behavior changes during the transition.

Dashboards and alerts based on `commandkit.*` observations must be updated.
The migration guide must state this explicitly because the compiler cannot detect it.

The API compatibility report cannot compare across the rename. Reset its
baseline to the first Writ release.
