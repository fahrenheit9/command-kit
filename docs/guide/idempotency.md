# Gateway and retries

**Three identities with separate responsibilities**

| Identity | Owner | Meaning |
| --- | --- | --- |
| Domain entity ID | Domain | Identifies a business entity. |
| CommandId | Server | Identifies an accepted command execution. |
| IdempotencyKey | Client | Identifies one intent across retries. |

## Call the gateway directly

For local calls without retry keys, the builder uses UTC and allows all commands. Supply an authorizer if the gateway must enforce access rules.

```java
var local = CommandGateway.builder(bus).build();
var direct = local.execute(new CommandSubmission<>(new Greet("Ada"), "greet"));
```

For retries, supply your application’s `CommandExecutionStore` and an explicit `CommandAuthorizer`. The gateway checks access before every lookup, including replays. Use `CommandAuthorizer.PERMIT_ALL` only when every caller may execute and replay the command.

```java
var gateway = CommandGateway.builder(bus)
        .authorizer(authorizer)
        .executionStore(store)
        .build();

var command = new Greet("Ada");
var key = new IdempotencyKey(UUID.randomUUID());
var fingerprint = CommandFingerprinter.SHA256.fingerprint("{\"name\":\"Ada\"}");
var submission = new CommandSubmission<>(command, "greet", key, fingerprint);
CommandExecution<String> first = gateway.execute(submission);
CommandExecution<String> replay = gateway.execute(submission);
```

The direct call skips storage. The next two calls share a receipt and result. Only `replay.replayed()` is true. Supply a fingerprint for keyed Java submissions. MVC sorts JSON object names recursively and preserves array order and decimal scale. Use a host-provided `CommandFingerprinter.hmacSha256(keyId, key)` bean for sensitive inputs. Store the complete fingerprint instead of retaining the request or command.

The builder also accepts `.clock(clock)`, `.scopeResolver(resolver)` with a `ScopedCommandExecutionStore`, and `.metadataProvider(provider)` to override bus metadata. Call `.observer(observer)` once per [observer](./observability) in notification order. Use `.failureClassifier(classifier)` for custom failure categories and `.auditExtractor(extractor)` to [allow specific audit fields](./audit).

## Migrate existing gateways

Version 0.8.0 removes the four-, six- and seven-argument constructors and all three `withObservers` overloads deprecated in 0.7.0. Update and recompile affected callers. You can keep `new CommandGateway(bus)` and `new CommandGateway(bus, authorizer)`.

Move the original settings onto one builder. Omit settings previously passed as `null`. For example, to keep a custom clock and classifier while observing keyed calls, use the following setup.

```java
var gateway = CommandGateway.builder(bus)
        .authorizer(authorizer)
        .executionStore(store)
        .clock(clock)
        .observer(observer)
        .failureClassifier(classifier)
        .build();
```

If you previously chained several `withObservers` calls, migrate only the last list and its options. Each call replaced the previous list, while `.observer(...)` appends to it.

## Choose a key policy {#policy}

**commandkit.idempotency.policy**

| Policy | Key omitted | Valid key supplied |
| --- | --- | --- |
| disabled | Dispatch | Reject |
| optional | Dispatch | Execute or replay |
| required | Reject | Execute or replay |

The default is `disabled` without a store and `optional` with one. Both optional and required policies need a store at startup. Add `.idempotencyPolicy(IdempotencyPolicy.REQUIRED)` before `.build()` to require keys in Java. Policy violations raise `IdempotencyPolicyException`. Direct bus dispatch bypasses the gateway.
