# ADR 0004 — Let the host persist keyed executions atomically

**Status** · Accepted

## Context

If a credit commits and the process stops before recording its result, a
retry can credit the account again. Recording success first creates the
opposite risk. The client could receive a receipt for a credit that rolled
back. Only the host knows how to include its business writes in a transaction.

## Decision

Define the contract in `CommandExecutionStore`. The host supplies the
implementation and owns the transaction. For a new key, reserve it, execute
the supplied handler and persist the receipt and typed result together
with the business changes. Roll back the reservation on failure.

Concurrent retries must converge on the first successful execution. Compare
the command type and [input fingerprint](0013-command-fingerprints.md) for an existing key. Return the
stored receipt and result for a match and reject conflicting input.

## Consequences

A separate response cache cannot provide this guarantee. Hosts choose their
schema, serialization, concurrency controls and retention policy. The demo's
in-memory store loses its history on restart.

Replay skips the handler and its pipeline. The host must authorize access
before lookup. A stored result describes the original operation and may
differ from the current state.

Atomicity ends at the transaction boundary. Hosts that also publish messages
can use a transactional outbox. This decision leaves transaction propagation
and database-specific implementation details open.
