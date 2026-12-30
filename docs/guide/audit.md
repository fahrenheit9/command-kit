# Gateway lifecycle and audit

Since 0.5.0, a `CommandObserver` can follow a submission even when the gateway
serves a stored result and skips the handler. Direct `CommandBus.dispatch` calls
use the [interceptor pipeline](./pipeline) instead.

## Spring Boot

Register an observer bean alongside your application services. In this example,
`AttemptAudit` is a host service that records one entry per attempt and updates
it by attempt ID. It uses independent storage if attempts must survive rollback.

```java
@Bean
CommandObserver attemptObserver(AttemptAudit audit) {
    return event -> {
        switch (event.stage()) {
            case SUBMITTED -> audit.start(event.attemptId(), event.correlationId());
            case RETURNED, REPLAYED, FAILED -> audit.finish(
                    event.attemptId(), event.stage(), event.executionId(), event.failure());
            case DISPATCHING -> {
                // Optional detail for the attempt already recorded.
            }
        }
    };
}
```

The default Boot gateway and the explicit Spring MVC gateway call all observer
beans in Spring order. Supply at most one `CommandFailureClassifier`. If you supply
a custom gateway, configure its observers yourself.

## Plain Java

Call `.observer(...)` once per observer. Each build snapshots the observers in registration order.

```java
CommandObserver observer = event -> System.out.println(event.stage());
var gateway = CommandGateway.builder(bus).observer(observer).build();
gateway.execute(new CommandSubmission<>(new Greet("Ada"), "greet"));
```

## Allow specific command fields

**Command fields are private by default.** Without an extractor,
`event.auditAttributes()` is empty. The observer never receives the command itself.

Suppose `UpdateUser` carries a UUID, an email address and a password. If your audit
requires the affected user's ID, explicitly select that one field in a Spring bean.

```java
@Bean
CommandAuditExtractor auditExtractor() {
    return command -> switch (command) {
        case UpdateUser update -> Map.of("userId", update.userId().toString());
        default -> Map.of();
    };
}
```

Register at most one extractor. In plain Java, pass the same extractor explicitly.

```java
var observed = CommandGateway.builder(bus)
        .observer(observer)
        .auditExtractor(extractor)
        .build();
```

Inside an observer, read
`event.auditAttributes().get("userId")` and handle a missing value.

- SUBMITTED and gateway authorization failures have no selected fields.
- With observers configured, selection runs once after gateway authorization
  and before validation or lookup. DISPATCHING, RETURNED, REPLAYED and subsequent
  failures share an immutable snapshot. A replay uses the current submission.
- If the extractor throws a runtime exception or returns a null map, key or
  value, the entire selection is discarded. The command proceeds normally.
- Every observer on this gateway can read the selection. Only return fields
  appropriate for all of them. Never serialize a whole command or use a
  reflection-based list of exclusions. New properties must stay private.
- The event's `toString()` omits the selection. Serializers can still access it.
  Keep these fields out of automatic log, metric and trace exports.

See [ADR 0015](https://github.com/fahrenheit9/command-kit/blob/main/docs/adr/0015-audit-field-allowlist.md)
for the reasoning and the implications for audit storage.

## Event order

| Path | Events in order |
| --- | --- |
| New keyed or unkeyed execution | SUBMITTED → DISPATCHING → RETURNED |
| Replay | SUBMITTED → REPLAYED |
| Authorization denial, key policy rejection or conflict | SUBMITTED → FAILED |
| Pipeline validation, handler failure or failed result write | SUBMITTED → DISPATCHING → FAILED |

Observation starts after the [attempt context](./context) is ready, before authorization.
HTTP decoding and metadata provider failures happen earlier. DISPATCHING marks entry
into the bus, where validation can still prevent handler invocation. Each attempt has
its own ID. RETURNED and REPLAYED carry the receipt's execution ID, so a replay can
refer to the original execution without exposing the retry key.

## Classify failures

An observed gateway emits one terminal `FAILED` event when a submission fails.
The caller receives the original exception. Classification affects observers and
the [submission outcome](./observability), leaving HTTP responses, rollback and
retry behavior to the transport and store.

### Mark a domain rejection

From 0.7.0, a runtime exception can implement `BusinessFailure`. This works in
plain Java and Spring without a classifier bean.

```java
public final class OrderClosedException extends RuntimeException implements BusinessFailure {
}
```

The gateway examines the exception that escaped the operation. It does not search
nested causes. A persistence exception wrapping a domain failure can signal a
failed write or commit, even after the handler has returned.

| Failure | Proposed category |
| --- | --- |
| `SecurityException`, a marked exception during authorization or an unrecognized failure during authorization | `AUTHORIZATION` |
| `BusinessFailure` after authorization, including a marked `CommandValidationException` | `BUSINESS` |
| Other command validation or idempotency policy violation | `VALIDATION` |
| Jakarta constraint violation in a Spring gateway | `VALIDATION` |
| Missing handler | `MISSING_HANDLER` |
| Retry key conflict | `CONFLICT` |
| Other runtime exception after authorization, including storage failures | `INFRASTRUCTURE` |

A JVM `Error` bypasses the classifier. The gateway reports `INFRASTRUCTURE`
to close observers and rethrows the error.

### Supply a host classifier

Use a classifier when you cannot modify an exception or want to override a
proposed category. For example, suppose an existing application throws
`CreditLimitExceededException` and the host wants to count a closed order as
a conflict. In Spring Boot or explicit Spring MVC, register one bean.

```java
@Bean
CommandFailureClassifier failureClassifier() {
    return (cause, fallback) -> switch (cause) {
        case CreditLimitExceededException rejected -> CommandObservation.Failure.BUSINESS;
        case OrderClosedException closed -> CommandObservation.Failure.CONFLICT;
        default -> fallback;
    };
}
```

In plain Java, omit `@Bean` and pass the same function to the builder.

```java
var gateway = CommandGateway.builder(bus)
        .observer(observer)
        .failureClassifier(failureClassifier())
        .build();
```

Return `fallback` for unknown failures. The gateway keeps the proposed category
if the classifier returns `null` or throws a runtime exception. Avoid retaining
exceptions or logging their messages. The classifier runs only when observers
are registered.

## Audit committed effects

**RETURNED is provisional.** An outer transaction may still roll back. FAILED can
also mean a connection was lost after commit. Use the host transaction to establish
which effects became durable.

For example, inside a [keyed execution store](./storage), after reserving a new key
and before committing, write the audit entry in the same transaction as the result.
The replay path returns the existing execution before reaching this block.

```java
var result = handler.get();
executions.save(candidate, result);
effectAudit.insert(candidate.commandId());
return new CommandExecution<>(candidate, result);
```

If any write fails, propagate the failure to roll back all writes. A successful
execution followed by a replay produces two attempts and one committed effect.
A rollback can leave an attempt and zero committed effects. For an external sink,
write an outbox entry in that transaction. A host `afterCommit` callback can signal
completion but cannot guarantee delivery across a crash.

## Privacy and failure policy

- Events contain the Java command class, stage, attempt and correlation IDs, and
  optional execution ID, failure category and explicitly selected audit fields.
  The gateway omits the full command, results, external
  type names, metadata attributes, keys, fingerprints and exception details.
- Treat IDs as linkable data. Restrict access, retain only the fields needed for
  the audit purpose, define deletion deadlines and purge expired records and exports.
- Observers run synchronously on the caller's thread and may run inside a transaction.
  Keep them fast and thread-safe. A runtime exception from one observer is ignored
  and later observers still run. Report sink failures independently. JVM errors propagate.
- An observer can still mark a shared transaction rollback-only or change other
  application state. Isolate best-effort writes. Enforce mandatory audit writes
  in the host transaction, outside these callbacks.
