# ADR 0010 — Authorize each command attempt before replay lookup

**Status** · Accepted

## Context

A replay returns the stored receipt and result without entering the bus pipeline.
A caller can lose access between two submissions. Even returning a conflict
could reveal that a key exists. A scope partitions keys but cannot tell us
whether the caller still has access.

## Decision

Bind the synchronous context first. Run the optional gateway `CommandAuthorizer`
and the bus policy before checking retry policy, resolving scope or consulting
the store. A policy throws to deny access. The same rule covers fresh execution
and access to an existing result. Check it again on every submission.

A contextual bus checks its policy before interceptors on direct dispatch.
Forwarding the same command within an attempt reuses the bus decision.
Nested dispatch starts a new attempt with a fresh decision.

## Consequences

The core has no authentication model or framework dependency. A gateway-only
policy does not cover standalone bus calls. A custom bus or wrapper must expose
its dispatch policy through `authorizer()` for replay protection.

The gateway cannot infer ownership from a key. Where reading the original
result requires a separate permission, the host must verify it in the store
before returning the result. Avoid persisting results that cannot be disclosed
safely. See [ADR 0008](0008-host-defined-idempotency-scope.md) for isolation.
