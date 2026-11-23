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
be public, accept exactly the annotated command type, return the configured business result,
and belong to eager singleton beans. Group cohesive handlers in ApplicationService classes.

Build/test the Maven reactor from the root. Keep examples excluded from Central publication.
Never commit credentials, private signing keys, generated artifacts, or fabricated publication badges.
