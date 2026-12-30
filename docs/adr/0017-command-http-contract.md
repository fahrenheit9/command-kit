# ADR 0017 — Separate envelope metadata from business input and declare HTTP outcomes

**Status** · Accepted

## Context

The MVC decoder rejected a property named `idempotencyId` inside `data` even
when Jackson and OpenAPI exposed that property. MVC also used a runtime sentinel
to choose HTTP 204, while clients generated from OpenAPI only knew the declared
result type. Replacing a gateway could silently disable local handler diagnostics.

## Decision

Command Kit owns the envelope. The host owns the names and meaning of fields in
`data`. Only the envelope supplies the retry key. Apply the usual Jackson input
rules and fingerprint the entire submitted data object on keyed requests.
Keep technical retry metadata separate from business identities as in [ADR 0002](0002-command-identities.md).

Use the declared command result type for both the initial response and replays.
`Command<Void>` means HTTP 204 without content. The deprecated `Command<NoResult>`
keeps the same contract until removal in 0.8.0. Other types mean HTTP 200 with a
nullable JSON result. Reject values incompatible with the declared raw type as
server errors. A failure during response mapping can follow a committed write.

The local scanner checks exposed classes once at startup, independently of gateway
selection. Hosts may disable the diagnostic when routing externally.

## Consequences

Applications may accept business properties that share envelope names. Changing
one on a retry changes the fingerprint. Existing clients must send a retry key
at the envelope level even if a command accepts a field with the same spelling.
Clients can predict the success status before dispatch. Migrate stored result
formats before removing support for a legacy acknowledgement value.
