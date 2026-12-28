# Storage and scopes

See the [PostgreSQL walkthrough](./postgresql) and [run the store contract](./testing#test-a-host-execution-store) against your adapter.

Retry keys are global by default. To isolate callers, register a `ScopedCommandExecutionStore` and an `IdempotencyScopeResolver` bean that reads trusted application data. A failed resolution stops the request before lookup.

For example, a Spring Boot application can supply a `CurrentWorkspace` service that returns a verified workspace ID or throws when unavailable.

```java
@Bean
IdempotencyScopeResolver idempotencyScopeResolver(CurrentWorkspace workspace) {
    return () -> IdempotencyScope.of("workspace", workspace.requireId());
}
```

The resolver runs once per permitted keyed request. Returning null or a global scope fails the request. Unkeyed calls skip resolution. A resolver requires a scoped store at construction. In plain Java, pass the resolver after the policy as the sixth gateway argument.

::: tip
**Changing scopes can run a command twice.** A retry in a new namespace cannot find the old receipt. Migrate entries using verified ownership or let the previous retry window expire before switching. Never fall back to a global lookup on a scoped miss.
:::

## Implement the store

Check your adapter with the [JUnit store contracts](./testing#test-a-host-execution-store).

```java
<R> CommandExecution<R> execute(
        CommandSubmission<R> submission,
        CommandReceipt candidate,
        Supplier<R> handler);
```

A scoped store implements `executeScoped` with an extra first parameter of type `IdempotencyScope`. The gateway calls this method even for `IdempotencyScope.GLOBAL`. Start or join a transaction covering the reservation, handler writes, receipt and result. The [PostgreSQL example](./examples#postgresql) uses Spring transaction management and versioned result formats. If the store joins an outer transaction, the result stays provisional until that transaction commits.

1. Atomically reserve the complete scope and key pair or read its committed entry. Preserve component order and case, for example with a JSON array. Use the empty array for global keys. Avoid delimiter joins and the redacted `toString()`.
1. On a hit, compare the [canonical command type](./http#public-names-versions-and-aliases) and complete fingerprint. Throw `IdempotencyConflictException` on mismatch. Otherwise return `stored.asReplay()` with the original receipt and result. The current attempt still has its own ID.
1. On a miss, invoke `handler.get()` once on the calling thread. Save the fingerprint and `new CommandExecution<>(candidate, result)` atomically with the business changes. Preserve null results. Roll back the reservation on failure.
1. Make concurrent retries converge on the committed entry. Version stored results across deployments and retain them for the agreed retry window. After deletion, reuse of a key can trigger fresh execution. If the connection fails during commit, retry with the same scope, key and input in a fresh transaction. See the [execution guarantees](https://github.com/fahrenheit9/command-kit/blob/main/docs/adr/0014-execution-guarantees.md) for failure recovery and external effects.

::: tip
**The demo is intentionally temporary.** Its synchronized in-memory store illustrates replay behavior in one process. Production needs durable storage and transaction boundaries covering business writes. External effects generally need an outbox.
:::
