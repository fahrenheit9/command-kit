# JMH benchmarks

Command Kit's first performance reference covers one synchronous caller with
a trivial handler. Use it to compare changes to the same code path on comparable
hardware. Production capacity also depends on the handler, contention, I/O and
the host's transaction policy.

## Reproduce the measurements

From the repository root, use Java 21+, Maven 3.9+ and Bash. Only the PostgreSQL
suite needs a Docker-compatible runtime.

```sh
mvn -Pbenchmarks -pl benchmarks -am clean package
benchmarks/run.sh pipeline
benchmarks/run.sh memory
benchmarks/run.sh postgres
python3 benchmarks/report.py pipeline
python3 benchmarks/report.py memory
python3 benchmarks/report.py postgres
```

The [benchmark module](https://github.com/fahrenheit9/command-kit/tree/main/benchmarks)
is opt-in and excluded from publication. It uses the PostgreSQL example's classes
directly. Rebuild the example without this profile for an executable Spring Boot JAR.

## Steam Deck baseline

Measured on 28 December 2026 against Command Kit 0.5.0-SNAPSHOT
([library revision 8980c2a](https://github.com/fahrenheit9/command-kit/commit/8980c2a)).

| Setting | Value |
| --- | --- |
| Machine | Valve Galileo, AMD Custom APU 0932, 4 cores, 8 logical CPUs |
| Power | AC, amd-pstate-epp, powersave governor, balance_performance preference |
| Platform | SteamOS x86-64, Linux 7.3.9-valve1-1-neptune-73-gfffd8382c37b |
| Runtime | Temurin 25.0.4+7, 512 MiB fixed heap, Maven 3.9.16 |
| JMH | 1.37, average time, one thread, two independent JVM forks per scenario |
| Warmup per fork | Four 1 s iterations for pipeline and memory, ten for PostgreSQL |
| Measurement per fork | Five 1 s iterations, GC profiler enabled |

The tables report mean time per operation with JMH's 99.9% confidence interval
half-width across the ten measurements. Estimated operations per second are
the reciprocal of mean time for this one caller. B/op is normalized allocation
in the benchmark JVM. It excludes memory used by a database server.
The Steam Deck uses dynamic clocks and a shared operating system. Treat small
differences, especially those with overlapping intervals, as inconclusive.

## Dispatch and routing

All paths reuse a command with a single string field. The handler returns that
field and JMH consumes the result. The JVM can inline the direct call almost
entirely. Dispatch includes the synchronous attempt context and ID generation.
The bus adds the interceptor and validator pipeline. The unkeyed gateway also
creates a receipt. No HTTP, serialization or database calls occur here.

| Scenario | ns/op ± error | Est. ops/s | B/op |
| --- | ---: | ---: | ---: |
| Direct method | 0.88 ± 0.01 | 1,137,663,076 | <1 |
| CommandDispatcher | 525.96 ± 13.20 | 1,901,282 | 408 |
| CommandBus | 568.58 ± 6.51 | 1,758,783 | 464 |
| Bus with validation | 589.79 ± 16.71 | 1,695,514 | 428 |
| Bus with 1 interceptor | 574.85 ± 8.69 | 1,739,588 | 480 |
| Bus with 5 interceptors | 599.15 ± 8.64 | 1,669,040 | 552 |
| Bus with 10 interceptors | 639.63 ± 16.43 | 1,563,399 | 672 |
| Spring bus | 610.75 ± 11.58 | 1,637,324 | 456 |
| Unkeyed gateway | 605.59 ± 13.31 | 1,651,282 | 488 |

The validation case accepts a nonblank string. Interceptors only call
`chain.proceed()`. The Spring case uses an eager singleton discovered by
`@EnableCommandKit` without AOP advice or Jakarta validation. Application context
startup and registration happen before timing.

With one pass-through interceptor the interval overlaps the plain bus result.
Ten interceptors added about 71 ns on this machine. The allocation counts
include JVM optimizations such as escape analysis, so differences between
independent forks need not follow the number of source-level allocations.

## Instrumentation

Compare these rows with the unkeyed gateway above. Each call observes both the
submission and its execution. Micrometer uses a `SimpleMeterRegistry`.
OpenTelemetry uses the SDK's default sampler through Micrometer Tracing with
no exporter. Export queues, network transport, log output and backends are
outside these measurements.

| Gateway instrumentation | ns/op ± error | Est. ops/s | B/op |
| --- | ---: | ---: | ---: |
| Micrometer metrics | 1,992.70 ± 73.03 | 501,832 | 3,008 |
| OpenTelemetry tracing | 1,603.86 ± 114.36 | 623,496 | 3,128 |
| Both | 2,602.05 ± 44.97 | 384,313 | 4,220 |

In this run, enabling both integrations added about 2 µs and 3.7 KiB per
submission relative to the uninstrumented gateway. This difference covers two
observations for a trivial handler. It does not predict the relative cost for
a command that queries a database or calls another service.

## Execution stores

Both suites use the same handler and precomputed fingerprint. Each operation
constructs a submission and a deterministic UUID key. A fresh key stores the
result. A repeated key reads an entry seeded before timing and skips dispatch.
Neither path writes business data.

| Store and path | Mean time ± error | Est. ops/s | B/op |
| --- | ---: | ---: | ---: |
| Memory, fresh | 724.04 ± 27.33 ns | 1,381,132 | 685 |
| Memory, replay | 595.75 ± 8.37 ns | 1,678,564 | 512 |
| PostgreSQL, fresh | 1.839 ± 0.232 ms | 544 | 25,338 |
| PostgreSQL, replay | 2.057 ± 0.135 ms | 486 | 31,829 |

The [in-memory test store](./testing) retains results by reference. The fresh
case replaces the store every 4,096 inserts to bound memory. This includes
the amortized cost of rebuilding and seeding the gateway.

Each PostgreSQL trial starts a dedicated PostgreSQL 18 Testcontainer (18.7 on this machine) and runs
the example's Flyway migrations before timing. The measured path uses one pooled
connection, Spring transactions, jOOQ and the demo's `PostgresExecutionStore`.
It includes local database round trips, locking and result encoding or decoding.
The server starts with `fsync=on` and `synchronous_commit=on`. The two stores
provide different durability guarantees.

An initial run with four warmups measured 2.110 ± 0.127 ms for fresh writes
and 2.301 ± 0.244 ms for replay. Replay times were still falling during the
first measurement iterations in both forks. The table uses a second run with
ten warmups for both paths. This change in protocol and normal run-to-run
variation preclude interpreting the difference as a code improvement.

The PostgreSQL intervals overlap. Replaying a receipt still requires a transaction,
a reservation attempt, a locked read and decoding. The handler itself only
returns a string, so this experiment does not establish a speed advantage
for either path. Replay protects against repeated business effects.

## Check for regressions

Keep the JSON files from `benchmarks/target/` outside the build directory before
running `clean`. After rebuilding and repeating the same suite, compare it with
the saved directory.

```sh
python3 benchmarks/report.py pipeline --reference /path/to/previous-run
```

A positive time delta means the current run took longer. Check allocations,
repeat the measurement on the same machine and review the samples from each
fork. CI checks that the scenarios run. It applies no timing threshold to shared
runners.
