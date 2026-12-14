# ADR 0003 — Dispatch synchronously to one typed handler

**Status** · Accepted

## Context

A caller needs to know whether an operation succeeded and what it returned.
For example, creating a user can return a user ID while disabling a user
may have no result. Both operations can belong to one application service.

## Decision

Declare the result on `Command<R>`. Route each dispatched command by its
concrete type to one handler and return the result to the caller on the
same call stack. Allow related handler methods to share a service.

Build the registry during configuration, reject duplicate handlers and
freeze the mapping before use. Validate that each handler accepts one
concrete command and matches its declared result. A Java `void` handler
is supported for `Command<Void>`.

## Consequences

Callers can use the result immediately and observe failures directly.
Handler selection is independent of registration order. Multiple listeners
would make ownership of both the result and failures ambiguous.

The caller waits for the handler. A host that needs queued work owns
delivery, scheduling and failure recovery. A consumer can dispatch the
command locally once it receives the work.
