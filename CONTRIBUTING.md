# Contributing

Use Java 21 or newer and Maven 3.9 or newer. Run `mvn clean verify` from the repository root.
The default build needs no external services. The optional `postgresql` profile
runs PostgreSQL 17 in Testcontainers and requires a Docker-compatible runtime.
CI enables this profile on Java 21 and 25.

Keep production code in command-core free of Spring, Jackson, SQL, and domain dependencies.
Follow AGENTS.md for formatting and English comments. Include meaningful tests for behavior changes.
Describe API compatibility implications in pull requests. Never commit credentials or signing keys.

## Documentation

Use Python 3.10+, Node.js 24 and npm from the repository root. Start the VitePress development server
and open the URL ending in `/command-kit/`.

```sh
npm ci --prefix docs
python3 scripts/build-javadoc.py
npm --prefix docs run dev
```

Edit the landing page in `docs/index.md` and the guides in `docs/guide/`.
Update navigation in `docs/.vitepress/config.mjs` and keep old bookmarks working
through `docs/.vitepress/legacy.json`. Architecture decisions stay in `docs/adr/`.

Stop the development server and verify the production site before submitting changes.

```sh
npm --prefix docs run build
python3 scripts/check-docs.py
npm --prefix docs run preview
```

The production build regenerates Javadoc for the library modules. The link check
covers the guides, legacy bookmarks and generated API pages. CI uploads the verified
site for Pages publication on main. Keep both `docs/public/javadoc/` and
`docs/.vitepress/dist/` out of commits.

To rehearse Pages on a snapshot checkout, use the commands below. The test
builds two simulated releases from the current sources and checks that a development
update preserves both archives byte for byte. It uses no GitHub credentials.

```sh
python3 scripts/docs_site.py build
python3 scripts/test_docs_site.py
```

For a local version menu, place release assets in `target/bundles/` as
`MAJOR.MINOR.PATCH.zip` alongside `dev.zip`. Use a fresh output directory.

```sh
python3 scripts/docs_site.py assemble --site target/preview/command-kit
python3 -m http.server 8000 --bind 127.0.0.1 --directory target/preview
```

Open `http://127.0.0.1:8000/command-kit/`. Keep snapshot-only installation
instructions inside `<!-- dev -->` and `<!-- end -->` markers. Use
`<!-- release -->` for text specific to a published guide.

With Gradle 9.2.1 on PATH, run the snippets from the installation and quick start
guides in temporary projects. The first command uses the stable release. The second
installs the local starter and its dependencies in your Maven repository, as in CI.

```sh
python3 scripts/check-quickstart.py
python3 scripts/check-quickstart.py --reactor
```

Include the checks performed, compatibility impact and any migration steps in the
pull request. Ask a maintainer to review the change. Follow the [security policy](SECURITY.md)
for confidential reports.

## Test coverage

Run both steps from the repository root to reproduce the CI coverage check.

```sh
mvn -Pcoverage,postgresql clean verify
python3 scripts/check-coverage.py
```

After both Java versions pass on `main`, Verify publishes the
[Java 25 report](https://fahrenheit9.github.io/command-kit/coverage/) alongside
the documentation. The README badge shows aggregate line coverage from the
same report. To refresh Pages manually, run Verify on `main` with snapshot
publication unchecked.

Open `coverage/target/site/jacoco-aggregate/index.html` or download the
`jacoco-java-21` or `jacoco-java-25` artifact from the Verify workflow.
Follow module and package links to a class. Red lines were missed, yellow
lines were partially covered, and yellow diamonds indicate untested branches.

The report combines tests and classes from command-core, command-test, command-store-testkit,
command-spring, command-spring-web, command-spring-openapi and command-spring-starter. Example tests still run but do not affect either total.
The coverage profile adds a report-only module that skips installation and deployment.

The initial Java 25 baseline was 565/600 lines (94.17%) and 244/276 branches
(88.41%). CI requires at least 85% coverage for each metric independently.
A shared threshold keeps the rule simple and leaves room for variation as the
code evolves. The Python step checks unrounded totals from jacoco.xml.
CI uploads the report even when the coverage check fails so you can inspect regressions.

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

## Review dependency updates

Dependabot checks Maven daily at 06:00 UTC and GitHub Actions weekly.
Review Spring Boot parent updates separately and let the parent manage
Spring Framework versions. Dependabot groups minor and patch updates for
Maven plugins and leaves major updates separate.

Review upstream changes and the proposed diff, then wait for Java 21 and 25
CI checks to pass before merging manually. For changes to publishing plugins,
follow the rehearsal instructions in [RELEASING.md](RELEASING.md).

## README badges

All six badges use the Shields.io flat style. The coverage check and API advisory
generate [endpoint JSON](https://shields.io/badges/endpoint-badge) alongside the
reports at `coverage/badge.json` and `compatibility/badge.json` on Pages.
Each badge links to its corresponding report. The API advisory remains optional.

## Public API advisory

The [Public API advisory](.github/workflows/api-compatibility.yml)
runs on pull requests, main, maintenance branches, pushed release tags and manual
dispatch. Verification, Pages and publication have no dependency on this workflow.
During 0.x, findings and unavailable comparisons are informational. Keep this
workflow out of required status checks.

Use Java 21+, Maven 3.9+, Python 3 and curl from the repository root.

```sh
mvn -Papi-compatibility -pl api-compatibility -am -DskipTests clean verify
python3 api-compatibility/test_report.py
```

Pages collects the report from the same main run without waiting for the advisory.
If the artifact is missing or late, the [public report](https://fahrenheit9.github.io/command-kit/compatibility/)
and README badge show that it is unavailable until the next deployment.

Open `api-compatibility/target/report/index.html` or download the
`public-api-advisory` artifact. The job summary counts affected types per
library. Follow the HTML links for individual members. Only a completed
comparison with zero breaks indicates no detected incompatibility. Missing
inputs, tool failures, removed libraries and new modules have distinct statuses.
The tests compile a deliberately incompatible pair of JARs and simulate failures.

Run `python3 scripts/check-internals.py` after Maven verification. Review any
new dependency against [ADR 0019](docs/adr/0019-java-api-boundaries.md) before
changing the allowlist.

japicmp checks public and protected Java API outside internal packages. The
reactor supplies the same third-party classpath on both sides. Examples stay
outside the comparison. Review HTTP, serialization and runtime behavior separately.

The [baseline](api-compatibility/baseline.json) pins Maven Central JARs by release
and SHA-256. To advance it, review the published modules, update the version and
all checksums together, and list only modules introduced since that release under
`new`. Keep [the reporting module](api-compatibility/pom.xml) dependent on all
published libraries so Maven packages them before comparison. Document any
intentional breaks and migration steps in the changelog.

## Maven build

The root POM owns Java 21 compilation, parameter names, UTF-8 encoding and Maven
plugin versions. Only the Spring integrations and Spring examples import
`spring-boot-dependencies`. Only executable Spring examples activate the Boot
plugin. Keep JUnit and AssertJ test-scoped in the framework-free modules.

When updating `spring-boot.version`, compare the jOOQ runtime version managed by
the BOM with `jooq.version` in the PostgreSQL example. The latter controls both
the code generator and its metadata extension. Imported BOM properties are
unavailable to plugin configuration.

Run these checks from the repository root before and after build changes.
Compare the active plugins and dependencies in the effective POMs. The runtime
tree for `command-core` should contain only the module itself.

```sh
mvn -Pcoverage,postgresql help:effective-pom -Doutput=target/effective-pom.xml
mvn -pl command-core -am dependency:tree -Dscope=runtime
python3 scripts/test_release.py
```
