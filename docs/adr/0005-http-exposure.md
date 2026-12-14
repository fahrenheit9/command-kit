# ADR 0005 — Make HTTP exposure explicit and leave authorization to the host

**Status** · Accepted

## Context

A service may handle both user requests and internal maintenance commands.
Discovering a new maintenance handler must never publish an endpoint for it.
An earlier registry also classified commands as public or authenticated.
That distinction could not express who may modify a particular account.

## Decision

Enable HTTP deliberately. Require the host to map external names to allowed
command classes through `CommandTypeRegistry`. Decode only registered names.
Keep this mapping independent of the handler registry.

The host authenticates callers and enforces access rules before any replay
lookup. A registered name tells the decoder which payload to accept. It
grants no permission to execute a command or read a stored result.

## Consequences

An internal command needs no public name. A public name can survive a Java
class rename. Adding a handler alone leaves the HTTP surface unchanged.

Hosts must protect the HTTP entry point even when handlers already check
permissions. A matching retry can return a result without invoking a handler.
