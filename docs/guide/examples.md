# Run the examples

With Java 21+ and Maven 3.9+, build the repository and run the two local examples. No broker, external database, or Docker is required.

```bash
git clone https://github.com/fahrenheit9/command-kit.git
cd command-kit
mvn clean verify
java -jar examples/spring-bus/target/spring-bus-*.jar
java -cp "examples/plain-java/target/classes:command-core/target/classes" ovh.fahrenheit.commandkit.plain.PlainJavaDemo
```

Both examples print `Hello, Ada!` and exit. On Windows use a semicolon between classpath entries. For the HTTP example, start the server and send a command from a second terminal.

Try [Spring Modulith and CQRS](./modulith) to run two modules with a transactional outbox and an in-memory database.

## Submit an HTTP command

```bash
java -jar examples/spring-demo/target/spring-demo-*-exec.jar
```

```bash
curl -i -X POST http://localhost:8080/api/commands \
  -H 'Content-Type: application/json' \
  -d '{"type":"CreateUser","data":{"name":"Ada"},"idempotencyId":"8b4de272-376f-4bbd-a6ce-5adb09de7c47"}'
```

You receive HTTP 200 with the new user ID. Read the original execution ID from `Command-Id` and the current operation UUID from `Correlation-Id`. Supply one optional `Correlation-Id` UUID to correlate requests.

```json
{"value":"7ff212b6-dd4a-45b4-bdf7-a4624b44f662"}
```

Repeat the same request to receive the same result and `Idempotency-Replayed: true`. Reusing the key with a different name returns 409. Omit the key to run a fresh command. Void handlers return 204. Restarting clears the demo store.

## Replay a request after a restart {#postgresql}

Follow the [PostgreSQL walkthrough](./postgresql) for setup, concurrent requests and recovery.

The [PostgreSQL example](https://github.com/fahrenheit9/command-kit/tree/main/examples/spring-postgresql) serves the same HTTP commands. Stop the in-memory demo to free port 8080. Follow the [database and HMAC setup](https://github.com/fahrenheit9/command-kit/blob/main/examples/spring-postgresql/README.md#run-the-application) and start the application from the repository root.

```bash
java -jar examples/spring-postgresql/target/spring-postgresql-*.jar
```

Send the request above, restart the PostgreSQL demo with the same database and HMAC key, then send it again. The second response should contain the original user ID and `Command-Id` with `Idempotency-Replayed: true`. Check `GET /api/users` for a single new user.

Flyway applies the migrations at startup. Maven generates jOOQ classes from the SQL files without a running database. To exercise concurrent submissions, rollback, migrations and cleanup in a disposable PostgreSQL instance, start a Docker-compatible runtime and run the integration tests.

```bash
mvn -Ppostgresql -pl examples/spring-postgresql -am verify
```

To inspect execution counts and traces, [start the optional Grafana stack](./postgresql-observability).
