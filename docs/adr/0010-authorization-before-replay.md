# ADR 0010 — Authorize each command attempt before replay lookup

**Status** · Accepted

## Context

A replay returns the stored receipt and result without entering the bus pipeline.
A caller can lose access between two submissions. Even returning a conflict
could reveal that a key exists. A scope partitions keys but cannot tell us
whether the caller still has access.

## Decision

Bind the synchronous context first. Require an explicit authorizer on gateways
with storage. Check it before retry policy, scope resolution and storage.
From 0.7.0 the Spring scanner combines the optional host authorizer and handler
rule, in that order. The default gateway invokes this combined policy before
storage, or the host authorizer alone when the scanner is absent. Direct Spring
dispatch checks the combined policy before its internal interceptors.
Forwarding the same command within an attempt reuses both decisions. Nested dispatch and retries start fresh attempts.

## Consequences

The core has no authentication model or framework dependency. A gateway-only
policy does not cover standalone bus calls. As described in
[ADR 0012](0012-simple-command-bus.md), decorators only forward dispatch.
A custom gateway must explicitly include every rule protecting stored results.

The gateway cannot infer ownership from a key. Where reading the original
result requires a separate permission, the host must verify it in the store
before returning the result. Avoid persisting results that cannot be disclosed
safely. See [ADR 0008](0008-host-defined-idempotency-scope.md) for isolation.
