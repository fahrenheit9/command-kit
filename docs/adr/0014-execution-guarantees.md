# ADR 0014 — Coordinate keyed execution in one host transaction

**Status** · Accepted

## Context

A handler can finish before the database commits. A client can also lose the
reply after commit. [ADR 0004](0004-host-owned-storage.md) assigns persistence
to the host. This decision defines the boundary that makes retries safe.

## Decision

The gateway authorizes each attempt before lookup. Direct dispatch and
accepted unkeyed submissions bypass the store. Neither opens a transaction
on behalf of the application.

For keyed submissions, the host store starts or joins a transaction covering
the reservation, synchronous handler, business writes, receipt and typed
result. All participating writes must use the same transaction. The outermost
owner commits. Until then a returned result is provisional.

1. Reserve the complete trusted scope and client key atomically across
   instances. Use the global scope for an unpartitioned store. Never read
   another transaction's uncommitted result.
2. While another owner is active, wait for resolution or fail on timeout
   without dispatching. After rollback, a contender can acquire the key.
   Reject recursive acquisition of the same active key without waiting on
   the current call.
3. For an existing execution, compare the external type and complete
   [fingerprint](0013-command-fingerprints.md). Reject mismatches and
   unsupported formats as conflicts. Otherwise replay the original receipt
   and result, including a null result, without running the handler.
4. For a fresh reservation invoke the supplier once. Persist only comparison
   metadata, receipt and a replay-safe result snapshot. Propagate failures
   and roll back the entire unit, including the reservation.

| Interruption | Recovery |
| --- | --- |
| Reservation, handler or persistence fails before commit | Roll back. A later submission can acquire the key. |
| Connection lost during commit | Treat the outcome as unknown. Resolve the same scoped key in a fresh transaction. |
| Commit succeeds but the reply is lost | Replay the durable outcome on the next authorized submission. |

Command Kit performs no automatic retries. Never assume a failed response
means rollback. During retention, the guarantee is one committed local
effect per scoped key. A rolled-back attempt may have run the handler.
A restart loses in-memory history. External calls cannot be rolled back
by this transaction. Use a transactional outbox and consumer deduplication
for messages.

## Nested commands and Spring

Each public child dispatch gets a fresh command ID, keeps the correlation
ID and names the immediate parent as its cause. This also applies to bounded
recursion through the bus or gateway. The caller supplies any child key
explicitly and controls termination. Context restoration does not undo writes.

Use REQUIRED for the store and participating Spring handlers with the same
transaction manager and resources. A parent rollback discards successful
child writes and receipts. Propagate failures or mark the transaction for
rollback. A proxied REQUIRED child can mark the transaction rollback-only
even if its caller catches the exception. A plain Java call has no such
interceptor. REQUIRES_NEW can commit independently and NOT_SUPPORTED
suspends participation. Neither supports this atomicity guarantee.

## Consequences

The SPI is unchanged. Hosts remain responsible for isolation, timeouts,
retention and rollback rules. The Spring tests use independent H2 connections
and a preallocated key to exercise contention and transaction boundaries.
Each durable adapter must also verify first-use reservation, crash recovery
and isolation on its target database.
