# Project conventions

All code comments, documentation, errors, logs, tests, and UI text must be English.
Prefer airy formatting, blank lines between fields and logical steps, and same-line opening braces.
Always expand control flow across multiple lines and use braces.
Group public/package members before private methods. Introduce private-method groups with:

```text
////////////////////
// HELPER METHODS
////////////////////
```

Keep command-core production code JDK-only. Keep Spring/Jackson transport and proxy-aware discovery
in command-spring. No dependency on a host business model, SQL schema, or message broker.
Business commands contain payload only. Keep domain identities, server CommandId, and client
IdempotencyKey separate. The host execution store owns atomic receipt/result persistence.
The handler registry must be immutable after startup and reject duplicates. Handler methods must
be public, accept exactly one concrete command, return the configured business result,
and belong to eager singleton beans. Declare `@CommandHandler` and optional `@CommandAuthorize`
directly on concrete service methods. Keep interfaces and inherited declarations unannotated. Group cohesive handlers in ApplicationService classes.

Build/test the Maven reactor from the root. Keep examples excluded from Central publication.
Never commit credentials, private signing keys, generated artifacts, or fabricated publication badges.

## Test constants

Extract repeated values with the same meaning into named constants, including
paths, headers, identifiers and fixture values. Use `private static final` in
Java tests and share package-private `static final` constants across test
classes in the same module when appropriate. Keep expected wire values
independent of production constants and keep sample JSON readable.

## Test structure — Arrange, Act, Assert (AAA)

Separate phases in each Java test with a blank line. Put each phase label on
its own line immediately before the corresponding block.

- `// Arrange` prepares inputs, fixtures, mocks and preconditions.
- `// Act` invokes the behavior under test.
- `// Assert` checks results, effects or interactions.

Use `// Act & Assert` when an assertion invokes the behavior directly.
Omit empty phases. In a multi-step scenario, repeat the labels as needed to
keep each verification next to the action it checks.
