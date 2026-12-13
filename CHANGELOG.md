# Changelog

## Unreleased — 0.2.0

- Move the Spring modules to Boot 4.2 and Jackson 3.
- Resolve inherited generic handlers on final proxies and reject unadvisable final methods.
- Warn at startup when an HTTP command lacks a local handler. Improve starter diagnostics and IDE metadata.
- Missing handlers now raise `CommandHandlerNotFoundException` instead of `IllegalArgumentException`
  at dispatch. The MVC endpoint returns an empty HTTP 500 response for this failure.

## 0.1.0

- Introduce a JDK-only command bus with a fluent builder for typed and void handlers.
- Discover Spring handlers through their final proxies with `@EnableCommandKit`.
- Add a Spring Boot starter with a local bus by default and opt-in MVC endpoints.
- Run Jakarta validation before custom validators and infer concrete Spring validator types.
- Share the command registry and strict JSON decoder between direct and idempotent HTTP dispatch.
- Support mixed result types in one gateway with host-owned receipt and result persistence.
- Include three executable examples, a documentation site and verification and release workflows.
