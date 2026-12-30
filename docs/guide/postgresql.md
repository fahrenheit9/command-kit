# Retry a command with PostgreSQL

The [Spring Boot example](https://github.com/fahrenheit9/command-kit/tree/main/examples/spring-postgresql)
uses Flyway to create the tables and jOOQ to write users and receipts. The host owns the
schema, transaction and result codecs. For a dashboard and traces, use the separate
[observability stack](./postgresql-observability).

## Start a disposable database

From the repository root, use Java 21+, Maven 3.9+, Docker and OpenSSL.
Use synthetic data. Keep this shell open so the application can restart with the same secrets.

```bash
export SPRING_DATASOURCE_USERNAME=demo
export SPRING_DATASOURCE_PASSWORD="$(openssl rand -hex 24)"
export SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:15432/demo
export DEMO_HMAC_KEY="$(openssl rand -base64 32)"
docker run --rm -d --name command-kit-demo -p 127.0.0.1:15432:5432 \
  -e POSTGRES_USER=demo -e POSTGRES_PASSWORD="$SPRING_DATASOURCE_PASSWORD" postgres:17-alpine
mvn -pl examples/spring-postgresql -am package
docker exec command-kit-demo pg_isready -U demo
java -jar examples/spring-postgresql/target/spring-postgresql-*.jar --server.address=127.0.0.1 --server.port=18056
```

The example uses port 18056 to coexist with the in-memory demo. PostgreSQL 17 matches
the integration tests. jOOQ can log a dialect version warning on this version.

Wait for PostgreSQL to accept connections before starting Java. All replicas need the
same HMAC secret to compare [fingerprints](https://github.com/fahrenheit9/command-kit/blob/main/docs/adr/0013-command-fingerprints.md).
Changing it during the retry window can turn a valid retry into a conflict.

## Replay and conflict

In another shell, keep one client UUID per intended operation. The server assigns
a separate command ID. The [HTTP guide](./http) describes the envelope and the
[OpenAPI guide](./openapi) explains how to publish public command schemas.

```bash
submit() {
  curl -si http://127.0.0.1:18056/api/commands -H 'Content-Type: application/json' \
    -d "{\"type\":\"CreateUser\",\"data\":{\"name\":\"$1\"},\"idempotencyId\":\"$2\"}"
}
key=8b4de272-376f-4bbd-a6ce-5adb09de7c47
submit Ada "$key"
submit Ada "$key"
submit Grace "$key"
curl -s http://127.0.0.1:18056/api/users
```

Expect two 200 responses with the same user ID and `Command-Id`. The second has
`Idempotency-Replayed: true`. Changing the name returns 409 and leaves one Ada.
Stop Java with Ctrl+C, repeat only the Java command and submit Ada again.
The committed receipt survives the restart.

## Race two requests

Run once with a fresh key. Either request can win.

```bash
race=ce19507a-23be-4bdb-b969-84d55fd38653
submit Lin "$race" &
submit Lin "$race" &
wait
curl -s http://127.0.0.1:18056/api/users
```

Expect one Lin and one replay. At READ COMMITTED, a competing insert waits for
the reservation owner, subject to database timeouts. Commit makes the result available.
Rollback lets a contender reserve the key. The demo uses a global namespace.
For tenant isolation, resolve an ordered [scope](./storage) from trusted server
identity on every attempt. Component boundaries and case matter. The same key in
a different scope is independent. Authorization runs even on replay.

## Inject failures and verify rollback

Run the [integration tests](https://github.com/fahrenheit9/command-kit/blob/main/examples/spring-postgresql/src/test/java/ovh/fahrenheit/commandkit/spring/PostgresExecutionStoreIT.java)
from the repository root. Testcontainers creates an isolated database, so the HTTP demo can stay stopped.

```bash
mvn -Ppostgresql -pl examples/spring-postgresql -am verify
```

| Scenario | Expected outcome |
| --- | --- |
| Fail result encoding after a business write | Both write and reservation roll back. The key is available again. |
| Force a commit failure or roll back the enclosing transaction | No committed user or receipt remains. |
| Disconnect during execution | Another instance can retry after the failed transaction releases its reservation. |
| Lock a completed row during cleanup | The batch skips it. A later batch can remove it. |

The store joins or starts a REQUIRED transaction. Use the same data source and transaction
manager for business writes. An independent REQUIRES_NEW write can survive rollback.
If the commit outcome is unknown, retry in a fresh transaction with the same scope,
key and payload. The store can then replay a committed result or execute after rollback.
The demo performs no automatic retries. Run the [JUnit store contract](./testing#test-a-host-execution-store)
when implementing another adapter.

## Expiry and delivery

The host can schedule bounded cleanup, for example
`store.deleteCompletedBefore(clock.instant().minus(Duration.ofDays(30)), 500)`.
The database records completion before commit. Allow for the entire retry window,
transaction duration and clock skew. Incomplete rows and rows exactly at the cutoff
remain. A late retry can execute again after deletion. Keep readers for retained result
versions and restrict access to stored results and keys.

A database rollback cannot retract an email or broker publication. Write an outbox
record alongside the user and receipt, then let a relay deliver committed records.
A crash after delivery can cause redelivery. Deduplicate by stable event ID at the consumer.
See [execution guarantees](https://github.com/fahrenheit9/command-kit/blob/main/docs/adr/0014-execution-guarantees.md).

Stop Java and run `docker stop command-kit-demo` to discard the disposable database.
