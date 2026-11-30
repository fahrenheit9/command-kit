# Changelog

## Unreleased — 0.1.0

- Introduce a framework-neutral command API and a Spring integration module.
- Include typed handler discovery, validation, interceptors, and host-owned idempotency contracts.
- Infer the command type from the sole parameter of each `@CommandHandler` method.
- Map HTTP command names directly to command classes and leave access policies to the host application.
- Add a standalone example, documentation site, and verification/release workflows.

No version has been published to Maven Central yet.
