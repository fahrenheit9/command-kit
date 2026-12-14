# ADR 0008 — Keep command context generic and let the host define idempotency scope

**Status** · Accepted on 2026-12-14

## Context

Two callers can submit the same retry key and payload. In a single-user
application, returning the original result may be correct. In a shared
application, the same lookup could disclose another customer's result.
Only the host knows which callers may share a retry namespace.

The initial design added optional tenant and principal IDs to the execution
context. Those fields assume an identity model and leave other applications
needing more fields for devices, API clients or organizations. Even the
presence of an authenticated principal cannot tell us whether two users
should share a retry namespace.

## Decision

Keep the execution context independent of application identity. Use a global
idempotency scope by default and let the host replace the scope policy through
one extension point, `IdempotencyScopeResolver`.

### Execution context

- Keep the server-generated command ID, operation correlation ID, immediate
  causation ID and an immutable map of host-supplied metadata. The map defaults
  to empty. Business commands carry only their payload.
- Leave identity resolution to the host. The core defines no tenant, principal
  or organization fields. The MVC adapter does not infer a scope from the
  request principal or copy arbitrary client headers into trusted metadata.
- A client-provided correlation ID is useful for tracing. It cannot establish
  identity, grant access or select a retry namespace.

### Scope resolution

Global scope applies only when idempotency is enabled. It does not enable a
store or change whether a key is required. Existing stores keep their current
behavior when the host supplies no resolver.

Plain Java applications can supply a resolver to the gateway. In Spring, a
host bean overrides the global default. The starter needs no list of identity
strategies or scope property. The resolver can read trusted application
services directly. An application can isolate retries without placing any
identity in command metadata.

For example, consider an application where a workspace owns its retry keys.
The host's `CurrentWorkspace` service returns a verified, stable ID or throws
when no workspace is available.

```java
@Bean
IdempotencyScopeResolver idempotencyScopeResolver(CurrentWorkspace workspace) {
    return () -> IdempotencyScope.of("workspace", workspace.requireId());
}
```

For each permitted keyed submission, resolve the scope once before any store
access. Skip resolution for unkeyed calls. If a custom policy cannot establish
the required scope, reject the submission before lookup or execution. Never
silently fall back to global scope.

### Storage and replay

The store must use the same pair of scope and client key for reservation,
uniqueness, lookup, persistence and cleanup. Reject an incompatible store at
configuration time when a custom scope is required. Keep the scope separate
from the payload, the original client key and the server command ID.

| Same client key | Expected behavior |
| --- | --- |
| Same scope, matching type and payload | Return the original receipt and result if access is authorized. |
| Same scope, different type or payload | Report an idempotency conflict. |
| Different scope | Treat the submission independently, without consulting the other scope. |
| Required scope unavailable | Reject without calling the store or handler. |

## Consequences

Hosts that share a global store must decide whether global replay is safe.
Applications serving independent callers should configure isolation before
accepting keyed requests. A matching scope alone does not establish permission
to read a result. The host must authorize access even when replay skips the
handler pipeline.

Changing the resolver changes how existing records are found. A host should
migrate records using verified ownership or drain the previous retry window.
Looking up an old global record on a scoped miss could leak data. Ignoring
existing records could repeat business effects.

## Alternatives considered

- **Built-in identity fields and strategies.** Convenient for common cases,
  but each new identity model would expand the core API and its configuration.
- **Automatic principal detection.** Adding authentication could silently
  change lookup behavior for existing retry keys.
- **Scope encoded in the business payload.** This would let transport concerns
  affect command equality and could let a caller choose another scope.
