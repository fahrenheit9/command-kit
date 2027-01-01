# ADR 0018 — Keep command-core JDK-only when documenting nullability

**Status** · Accepted

## Context

Java and Kotlin callers need to know when a value can be absent. For example,
an unkeyed receipt has no retry key, while a null correlation ID passed to
the metadata constructor produces a non-null UUID. A handler can also return
null for an ordinary business result. [ADR 0017](0017-command-http-contract.md)
explains how HTTP distinguishes that case from a command without a result.

We evaluated three ways to communicate these contracts.

- **Javadoc and runtime checks** preserve the existing signatures and build.
  Callers must read the documentation, and invalid input may only surface at runtime.
- **JSpecify annotations** let Kotlin and Java analysis tools flag unsafe access
  to optional fields. Compiling annotated production sources still requires
  the annotation library, even with Maven scope `provided` or an optional
  dependency. In our [consumer probes](https://github.com/fahrenheit9/writ/blob/v0.7.1/command-core/NULLABILITY.md#jspecify-feasibility-check-for-void-commands),
  marking every dispatch result nullable weakened type information for ordinary
  commands. Changing the generic bound on `registerVoid` also changed which
  Kotlin commands it accepted.
- **External annotations** could preserve the core build. They would require
  separate distribution, synchronization with each API release and verification
  that consumer tools load them. We did not test this option.

## Decision

Keep production code in `command-core` compilable and runnable with the JDK
alone. Add no annotation dependency and publish no separate annotation
artifact at this time. Test dependencies remain outside this constraint.

Document accepted inputs and possible outputs separately in Javadoc. Check
required values at public boundaries with `Objects.requireNonNull` and validate
relationships such as the pairing of retry keys and fingerprints. Cover
these contracts with tests.

Keep `Command<Void>` for commands without a result. Callers should ignore
the dispatch result. Keep `Optional` for lookups such as `CommandContext.current()`
and preserve the existing record component types.

## Consequences

Existing adapters and consumers keep their signatures and dependency graph.
The core provides no machine-readable nullability guarantee for Kotlin or
Java analysis tools. Runtime checks protect invariants but cannot warn
callers about a nullable result before they dereference it.

Revisit this decision if a supported toolchain can deliver these contracts
without adding a production dependency, or if we reconsider the JDK-only
constraint. Before adoption, verify Java and Kotlin registration, dispatch
and replay for void, nullable and required results against published artifacts.
