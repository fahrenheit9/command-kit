# ADR 0009 — Use one optional metadata provider per root command

**Status** · Accepted

## Context

A pod can process commands for Alice and Bob in quick succession. Its hostname
is stable, while the authenticated user changes. Reading both at application
startup would capture the wrong user. Looking them up in each handler would
miss replay lookups and could give child commands different attributes.

[ADR 0008](0008-host-defined-idempotency-scope.md) leaves the meaning of
attributes to the host. A deployment might need information from several
sources, such as a runtime environment and an authentication service.

## Decision

Use one optional `CommandMetadataProvider` at the entry point. Its
`provide()` method returns a map of string attributes. The application
combines its sources inside that provider and decides how to handle
anonymous callers, unavailable sources and conflicting names.

Invoke the provider once when a root command starts, before scope resolution,
store access or handler execution. A singleton provider reads request-specific
state at invocation time. Separate root commands in one HTTP request each
get a fresh snapshot. Nested commands inherit the parent's immutable metadata.
A new gateway submission gets a fresh snapshot even if the store replays
a previous result.

Preserve the operation's correlation ID and any explicit host attributes.
Reject duplicate attribute names between the provider and the explicit map.
If the provider fails, stop before accessing the store. Without a provider,
the existing metadata behavior stays unchanged.

## Why one provider?

With a list of providers, two modules could both supply `userId`. Choosing
the first or last value would let registration order decide whose identity
reaches a scope resolver. Rejecting duplicates would still require each
module to coordinate attribute names and failure handling. The host already
knows which source is authoritative and can test that choice in one place.

Spring resolves a single candidate using its normal bean selection rules.
Ambiguous candidates fail startup. Command Kit never iterates over provider
beans or orders them.

## Consequences

The application can add sources without changing the core. Independently
installed modules cannot contribute attributes automatically. An application
that needs this behavior can compose those modules in its provider.

Attributes are transient. A host that needs the original execution pod for
an audit must persist it during the original execution. A replay may arrive
on a different pod. Adding attributes alone never changes retry isolation.
