# Architecture decision records

These records follow the development history of Command Kit. The early
decisions were documented retrospectively. Within the initial implementation,
the records move from project scope to dispatch and persistence.

Each record explains a design choice and its consequences. The
[project guide](../../README.md) describes the current API. An accepted
decision can precede its implementation.

| ADR | Decision | Development milestone |
| --- | --- | --- |
| [0001](0001-project-scope.md) | Keep Command Kit small and focused on commands | Initial implementation |
| [0002](0002-command-identities.md) | Keep business commands payload-only | Initial implementation |
| [0003](0003-typed-dispatch.md) | Dispatch synchronously to one typed handler | Initial implementation |
| [0004](0004-host-owned-storage.md) | Let the host persist keyed executions atomically | Initial implementation |
| [0005](0005-http-exposure.md) | Make HTTP exposure explicit and leave authorization to the host | HTTP authorization delegated to the host |
| [0006](0006-optional-spring-boot.md) | Make Spring Boot configuration optional | Modular bus and Boot starter |
| [0007](0007-spring-handler-discovery.md) | Discover Spring handlers on target classes and invoke through proxies | Spring proxy and discovery checks |
| [0008](0008-host-defined-idempotency-scope.md) | Keep command context generic and let the host define idempotency scope | Command context and idempotency scope |
| [0009](0009-single-command-metadata-provider.md) | Use one optional metadata provider per root command | Automatic host attributes |
| [0010](0010-authorization-before-replay.md) | Authorize each attempt before replay lookup | Gateway authorization |
| [0011](0011-optional-spring-security.md) | Keep Spring Security optional | Handler authorization |
| [0012](0012-simple-command-bus.md) | Keep dispatch independent of access policy | Bus decorators and replay |
| [0013](0013-command-fingerprints.md) | Fingerprint submitted command data | Replay equivalence and migration |
| [0014](0014-execution-guarantees.md) | Coordinate keyed execution in one host transaction | Execution and rollback guarantees |
| [0015](0015-audit-field-allowlist.md) | Keep command fields private by default in gateway observations | Gateway audit |
| [0017](0017-command-http-contract.md) | Separate envelope metadata from business input and declare HTTP outcomes | MVC and OpenAPI alignment |
| [0018](0018-jdk-only-core-nullability.md) | Keep command-core JDK-only when documenting nullability | Core API and extension contracts |
| [0019](0019-java-api-boundaries.md) | Keep a classpath API and check internal dependencies | Java compatibility and JPMS |

ADRs 0001 through 0015, 0017, 0018 and 0019 are accepted.

## Proposed decisions

| ADR | Proposal | Target release |
| --- | --- | --- |
| [0016](0016-rename-to-writ.md) | Rename Command Kit to Writ | 0.8.0 |
