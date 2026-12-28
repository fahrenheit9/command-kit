# Command Kit benchmarks

Run these JMH suites from the repository root with Java 21+, Maven 3.9+ and Bash.
Only the PostgreSQL suite needs a Docker-compatible runtime. The benchmark profile
builds the PostgreSQL example as a plain library so the runner can load its store
and migrations. Use a clean build without this profile to run the executable demo.
The benchmark module skips deployment and is absent from the default reactor.

```sh
mvn -Pbenchmarks -pl benchmarks -am clean package
benchmarks/run.sh pipeline
benchmarks/run.sh memory
benchmarks/run.sh postgres
```

Run one suite at a time on an idle machine with a stable power source. Allow a few
minutes for the pipeline and additional time for the stores. The PostgreSQL suite
starts disposable PostgreSQL 18 containers. No external database, credentials,
OTLP endpoint or Grafana stack is used.

## Compare runs

Each suite overwrites its own JMH JSON in `benchmarks/target/`. Keep a reference
outside `target` before rebuilding. For example, after a first pipeline run:

```sh
reference=$(mktemp -d)
cp benchmarks/target/pipeline.json "$reference/"
# After changing the implementation, rebuild with the same profile.
mvn -Pbenchmarks -pl benchmarks -am clean package
benchmarks/run.sh pipeline
python3 benchmarks/report.py pipeline --reference "$reference"
```

Use `python3 benchmarks/report.py memory` or `python3 benchmarks/report.py postgres`
for the other suites. A positive time delta means the new run took longer.
The throughput column is the reciprocal of single-thread mean time. The GC
profiler reports normalized JVM allocations. Neither figure measures server
capacity. Use the same JDK, heap, machine and settings for both runs. Repeat a
suspected regression across fresh forks and check the raw samples before drawing
conclusions. CI checks the scenarios without making noisy timing comparisons.

See the [Steam Deck baseline and methodology](../docs/guide/benchmarks.md).
