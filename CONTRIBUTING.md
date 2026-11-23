# Contributing

Use Java 21 or newer and Maven 3.9 or newer. Run `mvn clean verify` from the repository root.
No PostgreSQL, RabbitMQ, Docker, or external account is required for the tests.

Keep production code in command-core free of Spring, Jackson, SQL, and domain dependencies.
Follow AGENTS.md for formatting and English comments. Include meaningful tests for behavior changes.
Describe API compatibility implications in pull requests. Never commit credentials or signing keys.

For documentation, run `python3 scripts/check-docs.py` and preview with
`python3 -m http.server 8000 --directory docs`.
