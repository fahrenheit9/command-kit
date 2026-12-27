# ADR 0015 — Keep command fields private by default in gateway observations

**Status** · Accepted

## Context

An audit may need the identifier of an affected account. The same command can
carry a password, contact details or medical information. Passing the command
to every observer would expose all of those fields to generic logging and
monitoring code. A list of excluded fields would also expose newly added
properties until somebody updated the list.

## Decision

Gateway observations carry technical metadata by default. The gateway never
passes the command object to observers. Only the host can opt into sharing
selected fields by registering a `CommandAuditExtractor`. The host explicitly
selects each supported command type and each permitted field. Unrecognized
commands return an empty map. Adding a command property must never expand the
selection automatically.

After [gateway authorization](0010-authorization-before-replay.md), an observed
attempt runs the extractor once, before routing. SUBMITTED and gateway denials
have empty audit attributes. Subsequent events receive an immutable string map
for that attempt. On replay the selection comes from the current input. The
gateway keeps it out of the stored receipt, result and replay comparison.

A runtime exception, null map or null entry discards the entire selection.
The gateway preserves normal execution and failure handling. The event's
`toString()` omits both attribute names and values.

## Consequences

- Every observer on the gateway can read the selected fields. Review the
  allowlist against every destination before enabling it. An extractor is
  trusted application code and can still disclose inappropriate values.
- Treat extracted values as untrusted input. Gateway authorization precedes
  validation and does not establish that the submitted data is accurate.
- Never automatically export audit attributes to logs, metric labels or traces.
  A serializer can still read the map even though `toString()` omits it.
- Optional observation can lose attributes. For mandatory evidence of committed
  changes, use the [host transaction](0014-execution-guarantees.md).
