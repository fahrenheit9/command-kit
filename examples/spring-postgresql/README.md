# PostgreSQL execution store example

Follow the [PostgreSQL walkthrough](../../docs/guide/postgresql.md) to reproduce replay, conflicts and recovery.

This executable Spring Boot example uses the Command Kit starter, Flyway and jOOQ.
It stays out of Maven Central. The published Command Kit libraries keep their
existing dependencies and store SPI. The application owns the transaction,
database schema, migrations and result formats.

## What changes from the in-memory demo?

The regular JAR of [spring-demo](../spring-demo/README.md) provides the user model,
four commands, handlers, validation, interceptor, controllers and error handling.
[PostgresDemo](src/main/java/ovh/fahrenheit/commandkit/example/postgresql/PostgresDemo.java)
imports the shared configuration and supplies a persistent execution store,
a [jOOQ user repository](src/main/java/ovh/fahrenheit/commandkit/example/postgresql/JooqUserRepository.java)
and a stable HMAC key. The in-memory configuration stays in the other application.
The demo receives `command-spring-web` transitively from `spring-demo` and enables
the same HTTP endpoint in its own application properties.

## Run the application

Point `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and
`SPRING_DATASOURCE_PASSWORD` at a dedicated, initially empty PostgreSQL database.
The database user needs permission to create tables and indexes. Set
`DEMO_HMAC_KEY` to a Base64-encoded random secret of at least 32 bytes.
For a local trial, run `export DEMO_HMAC_KEY="$(openssl rand -base64 32)"`
once in the shell that launches the application. Keep the same key across
restarts and replicas. Replacing it changes fingerprints for existing retries.

From the repository root, build and run the example on port 8080.

```sh
mvn -pl examples/spring-postgresql -am package
java -jar examples/spring-postgresql/target/spring-postgresql-*.jar
```

Submit this request twice, restarting the application between calls if desired.

```sh
# The servlet context is /api and the command route is /commands.
curl -i http://localhost:8080/api/commands -H 'Content-Type: application/json' \
  -d '{"type":"CreateUser","data":{"name":"Ada"},"idempotencyId":"8b4de272-376f-4bbd-a6ce-5adb09de7c47"}'
curl http://localhost:8080/api/users
```

Both responses contain the same user ID and `Command-Id`. The second response
sets `Idempotency-Replayed: true` and the user list contains one Ada.
The [other HTTP examples](../spring-demo/README.md) work unchanged.

## Local observability stack

The optional [Compose project](observability/compose.yaml) starts PostgreSQL 18,
the application, Prometheus, the OpenTelemetry Collector, Tempo and Grafana.
The `observability` Maven profile adds dependencies only to this example.
Use Java 21+, Maven 3.9+, Docker Compose v2+, OpenSSL and Python 3.

From the repository root, build the demo and generate a local, ignored `.env`
once for a fresh stack. The application listens on loopback port 18089.
Grafana allows anonymous viewing on loopback port 3000. Use synthetic data only.

```sh
mvn -Pobservability -pl examples/spring-postgresql -am clean package
cd examples/spring-postgresql/observability
(umask 077; printf 'POSTGRES_PASSWORD=%s\nDEMO_HMAC_KEY=%s\n' \
  "$(openssl rand -hex 24)" "$(openssl rand -base64 32)" > .env)
docker compose up -d
python3 verify.py
```

[verify.py](observability/verify.py) waits for startup and checks the live panel
queries, trace contents, HTTP responses and stored user count. Leave the app
idle during the check. It sends `CreateUser` with a fresh key (200), repeats
the request (200), changes the name under the same key (409) and submits a
blank name with another key (400). Run it again to add another set of requests.

Open the [Grafana dashboard](http://127.0.0.1:3000/d/command-kit/). Expect four
additional submissions, two executions, one replay, one conflict and one
validation failure. The graphs show counts and mean latency by outcome.
Select the printed replay trace ID in the table. The submission span has no
execution or validation child. See the [walkthrough and sample curl requests](../../docs/guide/postgresql-observability.md#repeat-the-requests-by-hand).

The database is temporary. Stopping PostgreSQL clears its contents.
From the Compose directory, remove the stack and generated settings.

```sh
docker compose down -v
rm .env
```

## Generate the classes

From the repository root, run the following command with Java 21 or newer.

```sh
mvn -pl examples/spring-postgresql -am clean compile
```

The [Maven build](pom.xml) runs jOOQ's DDLDatabase during `generate-sources`.
It reads the example SQL migrations without a running PostgreSQL server or Docker.
PostgreSQL applies the scope column's `COLLATE "C"` clause. The generator skips
only that clause because its DDL parser cannot interpret the array collation.
The generated tables and records live under `target/generated-sources/jooq`.
Edit the migrations and regenerate instead of modifying or committing those files.

## Adapt the example

Copy these four files together into your application.

| Class | Responsibility |
| --- | --- |
| [PostgresExecutionStore](src/main/java/ovh/fahrenheit/commandkit/example/postgresql/PostgresExecutionStore.java) | Coordinates the Spring transaction and handler invocation. |
| [ExecutionRepository](src/main/java/ovh/fahrenheit/commandkit/example/postgresql/ExecutionRepository.java) | Reserves keys, locks rows, saves outcomes and deletes expired entries with jOOQ. |
| [ExecutionMapper](src/main/java/ovh/fahrenheit/commandkit/example/postgresql/ExecutionMapper.java) | Encodes results, checks replay compatibility and restores receipts. |
| [ResultFormat](src/main/java/ovh/fahrenheit/commandkit/example/postgresql/ResultFormat.java) | Defines the application codec and its version for one command. |

Use your own jOOQ code generation or copy the plugin
configuration and adjust its script path, output package and imports. The
example uses the Command Kit starter, Spring Boot jOOQ and Flyway starters,
the PostgreSQL Flyway module and the JDBC driver.

## Manage migrations

Boot runs Flyway against [db/migration](src/main/resources/db/migration)
at startup. V1 creates the execution table and its cleanup index. V2 creates
the application's `demo_users` table. The test-only V3 migration creates the
effects table for failure and concurrency tests.

If you ran an earlier development build with a separate index migration,
use a fresh database for this example. The V1 checksum and migration numbers
changed before release.

To reuse the store in an existing Flyway project, copy only
[V1](src/main/resources/db/migration/V1__command_executions.sql) under the
next available version. Keep applied migrations immutable. Use a trusted schema
on the connection search path for migrations and queries.

## Register the store

Follow the `commandStore` bean in `PostgresDemo`. The
[starter](../../command-spring-starter/README.md) discovers the store.
Set a trusted scope resolver for tenant isolation. Without one, keys are global.

Supply one format per concrete keyed command class. Choose a stable result
name and positive version independent of the HTTP command name. The host
encodes a replay-safe snapshot and decodes only the expected type. Never
resolve Java classes from stored data. SQL NULL represents a null result
(including Void) and bypasses both functions. An empty byte array is distinct
and can represent a legacy `NoResult.INSTANCE`. When migrating to `Command<Void>`,
convert those bytes to SQL NULL before retiring the old codec or wait for
the retention window to expire. A decoder must return a non-null result
for non-null bytes.

For example, if only version 1 of the `notify` format for the `write` command
used an empty acknowledgement, stop legacy writers, confirm the matching
rows and run this update in a transaction before deploying the new handler.

```sql
UPDATE command_kit_execution SET result_bytes = NULL
WHERE command_type = 'write' AND result_format = 'notify' AND result_version = 1
  AND completed_at IS NOT NULL AND octet_length(result_bytes) = 0;
```

Adapt the predicate to the exact legacy format. Other formats can have valid
empty payloads. Keep every receipt and verify a retry returns its original ID
without dispatch. See the [migration guide](../../docs/guide/http.md#commands-without-results).

A different command type or fingerprint conflicts. A format mismatch or
decoder failure stops replay without running the handler. Keep old readers
compatible within a version. Before switching to an incompatible format,
migrate stored results and their format metadata together or drain the retry
window. Never delete live entries to force a new attempt.

## Transaction guarantees

Use PostgreSQL READ COMMITTED and the same Spring JDBC transaction manager
and data source for all writes. A `TransactionAwareDataSourceProxy` lets jOOQ
use the connection bound to the current Spring transaction. The store starts or joins a REQUIRED transaction.
An insert reserves the ordered scope and key. A competing insert waits for
commit or rollback, subject to host timeouts. On commit the contender locks
and reads the original receipt and result. On rollback it can claim the key.
An outer transaction controls the final outcome. A handler using REQUIRES_NEW
can commit independently and break this guarantee.

No automatic retries run. After an uncertain commit, retry with the same scope,
key and input in a fresh transaction. Protect stored scope components, keys
and result bytes. Keep SQL bind values and database error details out of logs.
See [ADR 0014](../../docs/adr/0014-execution-guarantees.md) for external effects.

## Optional cleanup

Run a bounded batch from a separate maintenance job. Choose retention longer
than the retry window plus the longest transaction and expected clock skew.
Completion time comes from PostgreSQL when the result is written, before commit.

```java
int removed = store.deleteCompletedBefore(clock.instant().minus(Duration.ofDays(30)), 500);
```

Rows at the cutoff, incomplete rows and locked rows are skipped. A skipped row
can be collected in a later batch. Until deletion the original outcome still
replays. If cleanup deletes a row between conflict detection and lookup, lookup
fails closed. After deletion the same key can execute again, even for an old
retry. Leave cleanup disabled when keys must remain reserved indefinitely.

## Verification

Run `mvn -Ppostgresql -pl examples/spring-postgresql -am verify` from the repository root with a
Docker-compatible runtime. Testcontainers starts PostgreSQL 17. Spring Boot
uses `@ServiceConnection` to configure the test database and applies the same
migrations as the application. An isolated schema exercises the V1 to V2 upgrade. The [shared JUnit contract](../../command-store-testkit/README.md) checks replay,
concurrent reservations, conflicts, rollback, scoped keys and cleanup. Adapter tests
cover transactions, connection loss, migration, scope isolation and cleanup.

### Concurrent rollback and uncertain commits

The owner checks `pg_blocking_pids` on its transaction connection before it
rolls back. The contender then acquires the key. A separate test suspends
the owner's transaction and starts another with a local 250 ms lock timeout
and a three-second statement timeout. Only SQLSTATE `55P03` passes the check.
The timed-out attempt must never dispatch.

Each retry uses the same global scope, key and payload in a fresh transaction.

| Failure | Expected recovery |
| --- | --- |
| Lock timeout followed by owner commit | Replay the owner's receipt and result. |
| JDBC connection closed before commit | Execute once with a new receipt and replay it on the next retry. |
| Transaction manager throws just after a real commit | Replay the original receipt and result without dispatch. |

These tests control which side of commit fails at the JDBC or Spring boundary.
They do not simulate packet loss, a server crash or failover. A production
caller cannot infer the commit outcome from a connection error alone.
