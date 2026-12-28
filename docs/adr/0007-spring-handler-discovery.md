# ADR 0007 — Discover Spring handlers on target classes and invoke through proxies

**Status** · Accepted

## Context

A Spring proxy can hide annotations or generic type information declared
on the implementation. Calling the underlying target directly can bypass
transactional advice. The registry needs both the concrete method signature
and a method that the final bean actually exposes.

## Decision

Resolve handler metadata against the concrete target class. Validate the
public instance method and its resolved command and result types. Register
an invocation through the final Spring bean. A JDK proxy must expose the
method on its interface. Leave the interface signature unannotated, including
for generic interfaces. Declare both command annotations on the concrete
implementation when access is restricted. Public handlers need only
`@CommandHandler`. See [ADR 0011](0011-optional-spring-security.md).

Use eager singleton beans so the registry can be frozen after initialization.
Reject invalid signatures and duplicate registrations. Reject late handler
registrations instead of changing the live registry.

With the default scanner and gateway, warn once per exposed command class
that has no handler, even if it has several HTTP names. Do not scan the
entire classpath for command implementations. A shared module can contain
commands that another application handles.

## Consequences

Spring advice remains effective on invocable, advised methods. Hosts must
choose a proxy strategy that supports their handler methods.

A missing handler at dispatch raises `CommandHandlerNotFoundException`.
The HTTP adapter returns a 500 response (a problem document since 0.6.0) because the server accepted
the command type but could not dispatch it. An unknown external name is
a client input error and returns 400.
