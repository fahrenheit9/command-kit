# ADR 0012 — Keep dispatch independent of access policy

**Status** · Accepted

## Context

A decorator forwarding only `dispatch` previously inherited a missing policy.
A gateway could then return a stored result after the caller lost permission.
Checking the selected bus at startup forced every decorator to expose the
scanner's exact policy instance.

## Decision

Apply four principles when evolving the library.

1. Keep the core minimal. A JDK-only application can dispatch with a single
   instance method on `CommandBus`.
2. Keep features optional. Applications opt into storage, security, transport
   and observability independently.
3. Give each component an explicit responsibility. The gateway checks access
   before storage, the bus dispatches, and the host store owns atomic persistence.
4. Make safe usage straightforward. Spring wires the scanner policy directly
   into the gateway. Manual construction with storage requires an explicit
   policy, even for unrestricted results.

## Consequences

Decorators only forward dispatch. A gateway cannot infer access from a bus.
Custom gateway owners must supply all required policies. The Spring scanner
also checks direct dispatch before entering its pipeline. An outer decorator
can run before that check and must leave protected work to the pipeline.

See [ADR 0010](0010-authorization-before-replay.md) for the order of checks
and [ADR 0011](0011-optional-spring-security.md) for Spring handler rules.
