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

## OpenAPI and fingerprint comparison

Measured on 31 December 2026 during development of 0.7.0 on the Steam Deck described
above. The reference used production code from
[8994a3e](https://github.com/fahrenheit9/command-kit/commit/8994a3e2a586dcbd668221fd0061414052a44847) with
the new benchmark fixtures. Both runs used the same JDK, heap, GC profiler
and power profile. Each scenario ran in two JVM forks, each with four
one-second warmups and five one-second measurements. Times below are means
per operation with 99.9% confidence interval half-widths. B/op measures
allocation, including short-lived objects, rather than retained heap.

Run the following after building the benchmark profile. Save the JSON
outside the build directory before changing implementations.

```sh
benchmarks/run.sh openapi
python3 benchmarks/report.py openapi
for threads in 1 4 8; do
    benchmarks/run.sh fingerprint "$threads"
    python3 benchmarks/report.py "fingerprint-$threads"
done
```

### OpenAPI generation and cached access

The registry reuses one command class to isolate the effect of increasing
the number of canonical names and aliases per name. The generator now groups
wire names by canonical name once and sorts each group. Previously it scanned
all wire names for every canonical name. At 1,000 names with five aliases each,
this reduces six million registration comparisons to grouping 6,000 entries
and sorting the groups. Generation fell from 123.25 to 56.84 ms (54%).
With no aliases it fell from 68.40 to 51.91 ms, with a small allocation
increase from 54.68 to 54.99 MB. Small registries show no consistent gain.

Generation measures controller construction with a warmed mapper. It runs once
per controller in the application. Cached access measures `document()`, including
the defensive tree copy and server URL, excluding HTTP and serialization.
Its implementation stayed unchanged. At 1,000 names and five aliases, both
runs allocated 3.61 MB per copy. Treat changes in cached timings as run-to-run
variation. All twelve serialized documents matched byte for byte.

<details>
<summary>OpenAPI measurements with one caller</summary>

| Method | Names | Aliases | Before (ms) | After (ms) | Before B/op | After B/op |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| generate | 10 | 0 | 0.563 ± 0.065 | 0.560 ± 0.075 | 576,732 | 577,464 |
| generate | 100 | 0 | 5.265 ± 0.311 | 5.445 ± 0.264 | 5,535,703 | 5,568,065 |
| generate | 500 | 0 | 30.596 ± 1.887 | 26.423 ± 1.503 | 27,430,013 | 27,580,292 |
| generate | 1000 | 0 | 68.404 ± 3.339 | 51.910 ± 2.575 | 54,679,960 | 54,985,606 |
| generate | 10 | 1 | 0.669 ± 0.196 | 0.549 ± 0.027 | 576,692 | 578,434 |
| generate | 100 | 1 | 5.649 ± 0.441 | 5.528 ± 0.288 | 5,553,639 | 5,557,615 |
| generate | 500 | 1 | 31.407 ± 1.741 | 29.656 ± 2.884 | 27,523,132 | 27,558,062 |
| generate | 1000 | 1 | 75.547 ± 7.164 | 64.311 ± 11.350 | 54,977,061 | 55,089,551 |
| generate | 10 | 5 | 0.594 ± 0.032 | 0.722 ± 0.362 | 583,310 | 581,055 |
| generate | 100 | 5 | 6.564 ± 0.417 | 5.982 ± 0.386 | 5,595,627 | 5,583,429 |
| generate | 500 | 5 | 43.927 ± 3.451 | 28.066 ± 1.371 | 27,772,970 | 27,688,871 |
| generate | 1000 | 5 | 123.254 ± 3.809 | 56.839 ± 1.779 | 55,475,195 | 55,274,782 |
| serve | 10 | 0 | 0.012 ± 0.001 | 0.012 ± 0.000 | 46,496 | 46,656 |
| serve | 100 | 0 | 0.138 ± 0.054 | 0.107 ± 0.005 | 347,635 | 347,522 |
| serve | 500 | 0 | 0.935 ± 0.187 | 0.833 ± 0.063 | 1,678,061 | 1,678,011 |
| serve | 1000 | 0 | 2.945 ± 0.594 | 2.249 ± 0.065 | 3,342,925 | 3,342,920 |
| serve | 10 | 1 | 0.014 ± 0.001 | 0.012 ± 0.000 | 47,040 | 47,120 |
| serve | 100 | 1 | 0.110 ± 0.004 | 0.107 ± 0.004 | 353,575 | 353,700 |
| serve | 500 | 1 | 0.841 ± 0.093 | 0.836 ± 0.170 | 1,706,256 | 1,706,232 |
| serve | 1000 | 1 | 2.539 ± 0.240 | 2.496 ± 0.194 | 3,399,322 | 3,399,322 |
| serve | 10 | 5 | 0.016 ± 0.002 | 0.014 ± 0.001 | 49,600 | 49,680 |
| serve | 100 | 5 | 0.136 ± 0.008 | 0.131 ± 0.009 | 375,204 | 375,225 |
| serve | 500 | 5 | 1.092 ± 0.157 | 0.897 ± 0.058 | 1,810,711 | 1,810,613 |
| serve | 1000 | 5 | 2.878 ± 0.124 | 2.787 ± 0.170 | 3,608,108 | 3,608,108 |

</details>

### Fingerprint creation

Workers shared one configured fingerprinter and the same read-only JSON input.
Payloads included a non-ASCII title and notes padded to the listed UTF-8 size.
The byte-array path starts with encoded JSON, as used by the MVC decoder.
The string path includes strict UTF-8 encoding. Neither includes JSON
serialization or key generation. Multi-thread results measure average time
per operation per caller, not aggregate throughput.

For string input, passing the encoder's exact byte range to the JDK digest
or MAC avoids copying the payload when the buffer exposes its array. At
100 KiB, allocation fell by about 47% for both algorithms at all three thread
counts. With one caller, SHA-256 went from 216,003 to 113,587 B/op while
mean time remained near 459 µs. This is an allocation saving. The MVC
decoder already passes bytes and does not benefit from this change.

Each call still creates its own digest or MAC. These end-to-end measurements
do not isolate provider initialization or justify mutable shared state.
Eighty comparisons covering empty, ASCII, accented, three-byte and
supplementary Unicode inputs produced identical fingerprints on both versions.

For SHA-256 on 128 pre-encoded bytes with eight callers, the first comparison
showed a higher mean after the change. A second pair of runs measured
1.375 ± 0.145 µs before and 1.434 ± 0.135 µs after. The intervals overlap
in both comparisons. A small slowdown remains possible.

<details>
<summary>Fingerprint measurements with one JMH worker</summary>

| Input | Algorithm | Bytes | Before (µs) | After (µs) | Before B/op | After B/op |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| Bytes | SHA256 | 128 | 0.807 ± 0.021 | 0.791 ± 0.018 | 696 | 696 |
| Bytes | SHA256 | 1,024 | 1.309 ± 0.021 | 1.344 ± 0.074 | 696 | 696 |
| Bytes | SHA256 | 10,240 | 6.731 ± 0.100 | 6.754 ± 0.103 | 697 | 696 |
| Bytes | SHA256 | 102,400 | 60.367 ± 0.336 | 60.756 ± 0.464 | 732 | 704 |
| Bytes | HMAC | 128 | 1.367 ± 0.035 | 1.305 ± 0.019 | 1,256 | 1,256 |
| Bytes | HMAC | 1,024 | 1.831 ± 0.016 | 1.838 ± 0.039 | 1,256 | 1,256 |
| Bytes | HMAC | 10,240 | 7.214 ± 0.058 | 7.319 ± 0.104 | 1,256 | 1,256 |
| Bytes | HMAC | 102,400 | 61.576 ± 0.326 | 62.839 ± 1.361 | 1,224 | 1,280 |
| String | SHA256 | 128 | 1.657 ± 0.019 | 1.649 ± 0.014 | 1,208 | 1,064 |
| String | SHA256 | 1,024 | 3.470 ± 0.052 | 3.493 ± 0.076 | 3,056 | 2,060 |
| String | SHA256 | 10,240 | 46.514 ± 0.498 | 46.131 ± 0.955 | 22,464 | 12,192 |
| String | SHA256 | 102,400 | 459.479 ± 3.211 | 459.380 ± 11.702 | 216,003 | 113,587 |
| String | HMAC | 128 | 2.192 ± 0.025 | 2.156 ± 0.013 | 1,768 | 1,624 |
| String | HMAC | 1,024 | 4.001 ± 0.052 | 4.043 ± 0.145 | 3,648 | 2,608 |
| String | HMAC | 10,240 | 46.975 ± 0.324 | 46.653 ± 0.582 | 23,012 | 12,768 |
| String | HMAC | 102,400 | 459.973 ± 2.463 | 456.089 ± 8.622 | 216,563 | 114,091 |

</details>

<details>
<summary>Fingerprint measurements with 4 JMH workers</summary>

| Input | Algorithm | Bytes | Before (µs) | After (µs) | Before B/op | After B/op |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| Bytes | SHA256 | 128 | 0.776 ± 0.046 | 0.826 ± 0.078 | 664 | 688 |
| Bytes | SHA256 | 1,024 | 1.448 ± 0.206 | 1.346 ± 0.039 | 688 | 664 |
| Bytes | SHA256 | 10,240 | 6.667 ± 0.060 | 6.679 ± 0.060 | 664 | 688 |
| Bytes | SHA256 | 102,400 | 60.806 ± 0.901 | 60.809 ± 0.512 | 710 | 713 |
| Bytes | HMAC | 128 | 1.473 ± 0.067 | 1.506 ± 0.047 | 1,256 | 1,256 |
| Bytes | HMAC | 1,024 | 2.012 ± 0.049 | 2.002 ± 0.087 | 1,256 | 1,200 |
| Bytes | HMAC | 10,240 | 7.313 ± 0.059 | 7.488 ± 0.128 | 1,200 | 1,256 |
| Bytes | HMAC | 102,400 | 61.127 ± 0.688 | 61.298 ± 0.753 | 1,200 | 1,256 |
| String | SHA256 | 128 | 1.714 ± 0.063 | 1.669 ± 0.053 | 1,188 | 1,032 |
| String | SHA256 | 1,024 | 3.937 ± 0.136 | 3.889 ± 0.207 | 3,084 | 2,016 |
| String | SHA256 | 10,240 | 49.055 ± 1.526 | 50.129 ± 2.987 | 22,440 | 12,168 |
| String | SHA256 | 102,400 | 490.631 ± 16.988 | 468.997 ± 54.119 | 215,970 | 113,569 |
| String | HMAC | 128 | 2.346 ± 0.027 | 2.511 ± 0.187 | 1,768 | 1,624 |
| String | HMAC | 1,024 | 4.587 ± 0.091 | 5.068 ± 0.656 | 3,648 | 2,608 |
| String | HMAC | 10,240 | 49.466 ± 0.651 | 51.685 ± 6.258 | 23,000 | 12,744 |
| String | HMAC | 102,400 | 478.536 ± 6.370 | 499.914 ± 47.772 | 216,505 | 114,089 |

</details>

<details>
<summary>Fingerprint measurements with 8 JMH workers</summary>

| Input | Algorithm | Bytes | Before (µs) | After (µs) | Before B/op | After B/op |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| Bytes | SHA256 | 128 | 1.376 ± 0.056 | 1.562 ± 0.144 | 688 | 704 |
| Bytes | SHA256 | 1,024 | 2.117 ± 0.128 | 2.269 ± 0.117 | 664 | 664 |
| Bytes | SHA256 | 10,240 | 8.535 ± 0.249 | 8.936 ± 0.543 | 680 | 664 |
| Bytes | SHA256 | 102,400 | 77.117 ± 0.429 | 78.163 ± 2.416 | 704 | 720 |
| Bytes | HMAC | 128 | 2.535 ± 0.154 | 2.499 ± 0.085 | 1,256 | 1,256 |
| Bytes | HMAC | 1,024 | 3.074 ± 0.058 | 3.131 ± 0.080 | 1,256 | 1,256 |
| Bytes | HMAC | 10,240 | 9.783 ± 0.329 | 9.886 ± 0.233 | 1,268 | 1,256 |
| Bytes | HMAC | 102,400 | 78.191 ± 0.725 | 79.182 ± 1.173 | 1,256 | 1,200 |
| String | SHA256 | 128 | 2.432 ± 0.062 | 2.489 ± 0.055 | 1,188 | 1,060 |
| String | SHA256 | 1,024 | 6.900 ± 0.182 | 6.882 ± 0.292 | 3,100 | 2,056 |
| String | SHA256 | 10,240 | 84.284 ± 1.427 | 82.578 ± 1.824 | 22,408 | 12,164 |
| String | SHA256 | 102,400 | 737.022 ± 2.859 | 713.030 ± 5.865 | 216,001 | 113,553 |
| String | HMAC | 128 | 3.730 ± 0.275 | 3.618 ± 0.048 | 1,768 | 1,624 |
| String | HMAC | 1,024 | 7.830 ± 0.141 | 7.633 ± 0.199 | 3,648 | 2,608 |
| String | HMAC | 10,240 | 85.577 ± 2.247 | 84.388 ± 1.781 | 23,000 | 12,700 |
| String | HMAC | 102,400 | 788.522 ± 75.543 | 781.553 ± 88.260 | 216,561 | 114,133 |

</details>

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
