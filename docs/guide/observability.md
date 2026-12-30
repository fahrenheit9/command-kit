# Metrics, traces and structured logs

Since 0.5.0, Command Kit can report gateway submissions, bus executions and
validation checks through a shared Micrometer `ObservationRegistry`. The host
chooses the meter registry, tracing bridge, sampling and exporters. Both
observation and logging are off by default. The core library remains JDK-only.

[Run the PostgreSQL demo with Grafana, Prometheus, Tempo and the OpenTelemetry Collector](./postgresql-observability).

## Spring Boot

In a Boot 4.2 application with the [Command Kit starter](./boot), use the
application's existing observation registry. For example, add Actuator for
metrics and the OpenTelemetry starter for traces if you need both.

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-actuator</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-opentelemetry</artifactId>
</dependency>
```

Enable the features independently in `application.properties`.

```properties
commandkit.observation.enabled=true
commandkit.logging.enabled=true
logging.level.ovh.fahrenheit.commandkit.spring.CommandLoggingInterceptor=DEBUG
```

When the Micrometer observation API is absent the starter skips telemetry.
When the API is present and observation is explicitly enabled, supply one
`ObservationRegistry` bean with handlers for the desired outputs. The starter
does not install an exporter or expose a management endpoint. Logging works
without a tracing backend.

## Read the measurements

Use the timer count for event totals and total time divided by count for mean
latency. Each name measures a different boundary. Adding their counts or
durations together double counts work.

| Timer and span name | One sample for | Values of the `outcome` tag |
| --- | --- | --- |
| `commandkit.submission` | Each gateway attempt from SUBMITTED to its terminal event | `success`, `replay`, `validation`, `authorization`, `conflict`, `missing_handler`, `business`, `infrastructure` |
| `commandkit.execution` | Each entry into the bus interceptor, including rejected inputs | `success`, `validation`, `failure` |
| `commandkit.validation` | Each Spring Jakarta validation pass and each matching typed validator | `success`, `validation`, `failure` |

### Dashboard impact in 0.7.0

Existing metric names and allowed outcomes stay the same. When you adopt
[`BusinessFailure`](./audit#classify-failures), marked rejections move from
`infrastructure` or `validation` to `business` on `commandkit.submission` unless
your classifier overrides the default. Spring also keeps Jakarta violations
under `validation` if a classifier fails or returns null. Check alert thresholds
and compare counts by outcome across the deployment. Alerts on all failed
submissions still include business rejections.

The bus execution and validator timers keep their existing categories. A marked
subclass of `CommandValidationException` can produce a `business` submission
and a `validation` execution for the same attempt.

### Reading submission counts

For example, after a new command, an identical retry and a conflicting retry,
expect three submission samples, one execution sample and a single run of each
applicable check. If the first check rejects the command, later checks and the
handler are skipped. A direct `bus.dispatch` has no submission. A denial before
the interceptor has no execution. A successful return can still be followed by
an outer transaction rollback. See [audit and commit semantics](./audit).

To check the replay count locally with a Micrometer `MeterRegistry`, after at
least one replay, use the following lookup.

```java
long replays = meters.get("commandkit.submission")
        .tag("outcome", "replay")
        .timer()
        .count();
```

## Trace a retry

A tracing handler such as Micrometer Tracing's OpenTelemetry bridge uses the
same observations as the meter handler. An existing caller span remains the
parent. For a command with Jakarta validation, a trace can look like this.

```text
caller
├── commandkit.submission  success
│   └── commandkit.execution  success
│       └── commandkit.validation  success
├── commandkit.submission  replay
└── commandkit.submission  conflict
```

Replay and conflict skip the bus. A nested gateway call inherits the active
execution span. Failure spans receive a sanitized error containing only the
category. The caller still receives the original exception. Command Kit sends
no payload, result, external type name, retry key, audit fields or unique IDs
to observation handlers. Keep custom registry filters and exporters consistent
with the [audit field policy](./audit#allow-specific-command-fields).

## Structured execution logs

`CommandLoggingInterceptor` emits one SLF4J event per execution, at DEBUG on
success or WARN on failure. Configure the logging backend to render SLF4J
key-value pairs. The fields are `commandType` (Java class), `durationNanos`,
`outcome`, `correlationId` and, on failure, `exceptionType`. The interceptor
restores the previous MDC `correlationId` on exit. Replays produce no extra
handler log. Update parsers that used the earlier start and completion messages.

Boot's default text layout may show only `Command execution`. With Logback, add
`%kvp` to the pattern to see the fields. This changes the layout for all loggers.
For example, after building the repository, run the local demo.

```bash
java -jar examples/spring-bus/target/spring-bus-*.jar \
  --commandkit.logging.enabled=true \
  --logging.level.ovh.fahrenheit.commandkit.spring.CommandLoggingInterceptor=DEBUG \
  '--logging.pattern.level=%5p %kvp'
```

## Explicit wiring

For explicit Spring configuration, add `io.micrometer:micrometer-observation`
and expose a single bean. The scanner uses it for executions and validation.
The default Spring MVC gateway also discovers it as an observer.

```java
@Bean
CommandTelemetry commandTelemetry(ObservationRegistry registry) {
    return new CommandTelemetry(registry);
}
```

With a custom bus or gateway, register the same instance once at each boundary.
This example uses the adapter from `command-spring` with a manually built bus.

```java
var telemetry = new CommandTelemetry(registry);
var bus = CommandBus.builder()
        .interceptor(telemetry)
        .register(Greet.class, command -> "Hello, " + command.name() + "!")
        .build();
var gateway = CommandGateway.builder(bus).observer(telemetry).build();
```

Register additional [observers](./audit) with one `.observer(...)` call each before
`.build()`. Automatic per-validator timing is specific to the
Spring scanner.
