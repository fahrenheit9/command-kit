# Gateway and retries

**Three identities with separate responsibilities**

| Identity | Owner | Meaning |
| --- | --- | --- |
| Domain entity ID | Domain | Identifies a business entity. |
| CommandId | Server | Identifies an accepted command execution. |
| IdempotencyKey | Client | Identifies one intent across retries. |

## Call the gateway directly

Use `new CommandGateway(bus)` for unkeyed calls. For retries, choose an access policy and pass your application’s `CommandExecutionStore` as shown here or inject the Boot gateway with a store bean.

```java
var gateway = new CommandGateway(bus, CommandAuthorizer.PERMIT_ALL, store, Clock.systemUTC());
var command = new Greet("Ada");
var direct = gateway.execute(new CommandSubmission<>(command, "greet"));

var key = new IdempotencyKey(UUID.randomUUID());
var fingerprint = CommandFingerprinter.SHA256.fingerprint("{\"name\":\"Ada\"}");
var submission = new CommandSubmission<>(command, "greet", key, fingerprint);
CommandExecution<String> first = gateway.execute(submission);
CommandExecution<String> replay = gateway.execute(submission);
```

The direct call skips storage. The next two calls share a receipt and result. Only `replay.replayed()` is true. Supply a fingerprint for keyed Java submissions. MVC sorts JSON object names recursively and preserves array order and decimal scale. Use a host-provided `CommandFingerprinter.hmacSha256(keyId, key)` bean for sensitive inputs. Store the complete fingerprint instead of retaining the request or command.

## Choose a key policy {#policy}

**commandkit.idempotency.policy**

| Policy | Key omitted | Valid key supplied |
| --- | --- | --- |
| disabled | Dispatch | Reject |
| optional | Dispatch | Execute or replay |
| required | Reject | Execute or replay |

The default is `disabled` without a store and `optional` with one. Both optional and required policies need a store at startup. Append `IdempotencyPolicy.REQUIRED, null` to the gateway constructor above to require keys in Java. Policy violations raise `IdempotencyPolicyException`. Direct bus dispatch bypasses the gateway.
