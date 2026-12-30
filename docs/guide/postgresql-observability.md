# PostgreSQL observability demo

Follow a command from a Spring Boot request to a Grafana trace. Run an execution,
a replay, a conflict and a validation failure, then compare the four submissions
with the two calls that entered the bus.

The [Compose project](https://github.com/fahrenheit9/command-kit/tree/main/examples/spring-postgresql/observability)
runs the demo application and PostgreSQL 18. Prometheus scrapes the application's
internal management port every three seconds. The application sends OTLP traces
to the OpenTelemetry Collector over HTTP. The Collector forwards them to Tempo
over gRPC. Grafana reads both stores.

## Start the stack

Use Java 21+, Maven 3.9+, Docker Compose v2 or newer, OpenSSL and Python 3.
From the repository root, build the executable JAR and start the six services.

```sh
mvn -Pobservability -pl examples/spring-postgresql -am clean package
cd examples/spring-postgresql/observability
(umask 077; printf 'POSTGRES_PASSWORD=%s\nDEMO_HMAC_KEY=%s\n' \
  "$(openssl rand -hex 24)" "$(openssl rand -base64 32)" > .env)
docker compose up -d
python3 verify.py
```

Generate the ignored `.env` once per fresh stack. The Maven profile adds the
monitoring dependencies only to the example. The local demo samples every trace.
Only the application on `127.0.0.1:18089` and [Grafana](http://127.0.0.1:3000/d/command-kit/)
on port 3000 are published. Grafana allows anonymous viewing. Keep this setup
local and use synthetic data.

## Read the dashboard

The verification script waits for the data sources, sends four requests and
prints the four Tempo trace IDs. It runs the provisioned dashboard queries
through Grafana. Let it finish before sending other commands. Allow time for
the first scrape and trace indexing.

| Request | HTTP | Submission outcome | Execution spans |
| --- | --- | --- | --- |
| New user with a fresh key | 200 | success | 1 |
| Identical request and key | 200 | replay | 0 |
| Different name with the original key | 409 | conflict | 0 |
| Blank name with a fresh key | 400 | validation | 1 |

On a fresh run, the dashboard shows **4 submissions, 2 executions, 1 replay,
1 conflict and 1 failure**. Conflicts have their own counter. The validation
failure enters the pipeline and stops before the handler. Mean latency covers
all submissions since startup. The charts break down counts and mean duration
by outcome. See [metric boundaries](./observability#read-the-measurements).

Select a trace ID under **Gateway traces** to open the trace in the dashboard.
Compare the successful request with its replay. Both have an HTTP span and a
`commandkit.submission` span. Only the original execution includes
`commandkit.execution` and `commandkit.validation`. The built-in observations
use bounded outcomes and omit the name, raw retry key and result.

## Repeat the requests by hand

Keep this shell open so the first three calls share a key. On the second
response check for the original `Command-Id` and `Idempotency-Replayed: true`.

```sh
key=$(python3 -c 'import uuid; print(uuid.uuid4())')
submit_user() {
  curl -i http://127.0.0.1:18089/api/commands \
    -H 'Content-Type: application/json' \
    -d "{\"type\":\"CreateUser\",\"data\":{\"name\":\"$1\"},\"idempotencyId\":\"$key\"}"
}
submit_user Ada
submit_user Ada
submit_user Grace
key=$(python3 -c 'import uuid; print(uuid.uuid4())')
submit_user ""
curl http://127.0.0.1:18089/api/users
```

## Stop and reset

From the same directory, remove the demo containers and their disposable data.

```sh
docker compose down -v
rm .env
```

PostgreSQL uses temporary storage. Stopping its container clears users and
receipts. Use the [standalone example](./examples#postgresql) to experiment
with persistent data and application restarts.
