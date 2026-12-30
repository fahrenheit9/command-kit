# ADR 0011 — Keep Spring Security optional

**Status** · Accepted

## Context

Applications may secure the whole endpoint, expose public commands or dispatch
without HTTP. Spring method advice such as `@PreAuthorize` only runs when a
method is called. A replay skips that call.

## Decision

Let the default scanner associate a handler's `@CommandAuthorize` expression
with its concrete command type. Parse the expression at startup and evaluate it
against the current authenticated caller and command at the boundary defined by
[ADR 0010](0010-authorization-before-replay.md). By default, leave unannotated handlers
subject to host policies. From 0.7.0, hosts can opt into a shared authentication
requirement for unannotated handlers with `commandkit.security.require-authentication=true`. Keep authentication and the filter chain in the host.

Use a dedicated annotation so the library can check access without simulating
a method invocation or executing Spring's method advice twice. Missing Spring
Security classes and invalid expression syntax fail startup for protected handlers.

## Where to declare annotations

Declare `@CommandHandler` and the optional `@CommandAuthorize` on the same
method directly on the concrete service class. Reject both annotations on
interfaces and inherited declarations at startup, even if a subclass overrides
the method. A parent implementation can hide an interface rule, and unrelated
interfaces can supply conflicting rules. Rejecting those declarations keeps
access independent of interface order and visible beside the operation.

JDK proxy interfaces may expose an unannotated generic signature. The scanner
ignores compiler-generated bridge methods and invokes the final Spring proxy.

## Consequences

Spring Security remains optional. Applications must use the bus or gateway
for these rules to run. Direct service calls need their own protection.
A missing handler cannot provide a policy for historical results, so the
default scanner rejects that lookup.

Adding Spring Security leaves existing keys global. Warn when the default
gateway accepts keys without a resolver and Spring Security is present.
Offer explicit principal isolation for stable, unique authentication names.
Switching scope can execute an old retry again. Migrate records using trusted
ownership or drain the previous retry window first.
