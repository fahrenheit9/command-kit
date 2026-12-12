# Contributing

Use Java 21 or newer and Maven 3.9 or newer. Run `mvn clean verify` from the repository root.
No PostgreSQL, RabbitMQ, Docker, or external account is required for the tests.

Keep production code in command-core free of Spring, Jackson, SQL, and domain dependencies.
Follow AGENTS.md for formatting and English comments. Include meaningful tests for behavior changes.
Describe API compatibility implications in pull requests. Never commit credentials or signing keys.

For documentation, run `python3 scripts/check-docs.py` and preview with
`python3 -m http.server 8000 --directory docs`.

## Java tests

Place a comment on its own line immediately before each phase and leave a blank
line between phases. Omit phases that have no corresponding statements.

- `// Setup` prepares test-specific data and fixtures.
- `// Exercise` invokes the behavior under test.
- `// Verify` checks the result or side effects.
- `// Exercise & Verify` applies when the assertion itself invokes the behavior,
  such as `assertThatThrownBy(...)`.

Repeat phases when a stateful scenario needs intermediate checks. Give independent
behaviors separate tests and use parameterized tests for variations of the same case.
