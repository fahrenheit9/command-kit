# ADR 0006 — Make Spring Boot configuration optional

**Status** · Accepted

## Context

Explicit Spring configuration made integration predictable but required
Boot applications to repeat the same wiring. Putting that wiring in the
dispatch API would also burden plain Java applications.

## Decision

Offer three ways to assemble the same command pipeline.

- Plain Java callers build a bus with `command-core`.
- Spring applications can opt into discovery with `@EnableCommandKit`
  from `command-spring`.
- The Boot starter supplies auto-configuration and backs off where the
  application supplies its own components.

Keep local dispatch usable without an HTTP registry or execution store.
Enabling web support remains a separate choice under
[ADR 0005](0005-http-exposure.md).

## Consequences

A Boot application can register an application service and inject the bus
without manually wiring the pipeline. A library using the core can leave
the choice of container to its consumer.

The project maintains multiple assembly paths. Tests must cover default
wiring and host overrides as well as dispatch without a Spring context.
