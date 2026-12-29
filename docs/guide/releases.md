# Releases and reference

## Stable and development versions

Use the [__STABLE__ release documentation](https://github.com/fahrenheit9/command-kit/tree/v__STABLE__) for the published API. <!-- dev -->This guide follows [main](https://github.com/fahrenheit9/command-kit/tree/main).<!-- end --> Check the [changelog](https://github.com/fahrenheit9/command-kit/blob/main/CHANGELOG.md) for release notes.

CI verifies the five Java examples on Java 21 and 25. The release build includes the parent POM and seven libraries. The examples, migrations and generated jOOQ classes stay in the example projects. See [GitHub Releases](https://github.com/fahrenheit9/command-kit/releases) for available versions and release notes.

The version menu keeps the current page when available. The root serves the highest
stable release, each release from 0.6.0 has its own archived guides and Javadoc,
and Development follows main. Earlier releases remain available as Git tags.
The coverage report always follows main.

## Module guides

- [Core API](https://github.com/fahrenheit9/command-kit/tree/main/command-core)
- [Testing utilities](https://github.com/fahrenheit9/command-kit/tree/main/command-test)
- [JUnit store contracts](https://github.com/fahrenheit9/command-kit/tree/main/command-store-testkit)
- [Spring integration](https://github.com/fahrenheit9/command-kit/tree/main/command-spring)
- [MVC transport](https://github.com/fahrenheit9/command-kit/tree/main/command-spring-web)
- [OpenAPI](https://github.com/fahrenheit9/command-kit/tree/main/command-spring-openapi)
- [Spring Boot starter](https://github.com/fahrenheit9/command-kit/tree/main/command-spring-starter)

## Project reference

The [aggregate Javadoc](/javadoc/index.html) follows the site build. Start with the
[bus](/javadoc/ovh/fahrenheit/commandkit/core/CommandBus.html),
[gateway](/javadoc/ovh/fahrenheit/commandkit/core/CommandGateway.html) and
[store contract](/javadoc/ovh/fahrenheit/commandkit/core/CommandExecutionStore.html).
Use the [security policy](https://github.com/fahrenheit9/command-kit/blob/main/SECURITY.md) for private vulnerability reports.

The [API compatibility report](https://fahrenheit9.github.io/command-kit/compatibility/)
compares main with a pinned Maven Central release. Open a module to inspect binary
and source changes. The badge counts modules requiring review. An incomplete
comparison is marked separately. The report is advisory throughout 0.x.

The [coverage report](https://fahrenheit9.github.io/command-kit/coverage/) tracks lines and branches across the library modules.

The [architecture decision records](https://github.com/fahrenheit9/command-kit/tree/main/docs/adr) explain the project scope and the choices behind the public API.

Maintainers can follow the [release guide](https://github.com/fahrenheit9/command-kit/blob/main/RELEASING.md) to publish a new version or backport a fix.

Native images are outside the verified JVM matrix. Test reflection, proxies and JSON binding in your own native executable. See the [contribution guide](https://github.com/fahrenheit9/command-kit/blob/main/CONTRIBUTING.md) for development conventions.

## Example projects

**[Plain Java](https://github.com/fahrenheit9/command-kit/tree/main/examples/plain-java)** — Build a bus and dispatch a typed greeting without a framework.

**[Spring Boot](https://github.com/fahrenheit9/command-kit/tree/main/examples/spring-bus)** — Discover an application service and run a local command without HTTP.

**[Spring Modulith](./modulith)** — Separate commands and queries and test transactional outbox writes.

**[MVC demo](https://github.com/fahrenheit9/command-kit/tree/main/examples/spring-demo)** — Compare the in-memory store with the [PostgreSQL example](./examples#postgresql) using the same HTTP commands.

**[PostgreSQL](https://github.com/fahrenheit9/command-kit/tree/main/examples/spring-postgresql)** — Follow a retry across restarts with Flyway and jOOQ.
