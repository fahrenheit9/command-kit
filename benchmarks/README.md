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
benchmarks/run.sh openapi
for threads in 1 4 8; do
    benchmarks/run.sh fingerprint "$threads"
    python3 benchmarks/report.py "fingerprint-$threads"
done
python3 benchmarks/report.py openapi
```

Run one suite at a time on an idle machine with a stable power source. Allow a few
minutes for the pipeline and additional time for the stores. The PostgreSQL suite
starts disposable PostgreSQL 18 containers. No external database, credentials,
OTLP endpoint or Grafana stack is used.

## OpenAPI and fingerprint workloads

- `openapi` measures controller construction (including schema generation)
  separately from `document()` on an existing controller. The latter copies
  the cached tree and sets the server URL. Neither operation includes MVC,
  JSON serialization or network I/O. Setup builds 10, 100, 500 or 1,000
  canonical registrations with 0, 1 or 5 aliases each. All use the same
  record class to vary wire names independently of schema complexity.
  Warmup makes this a repeated generation cost, not a cold startup estimate.
- `fingerprint N` runs N JMH workers sharing one configured fingerprinter
  and read-only input. Setup creates JSON with a non-ASCII title and notes
  padded to 128 B, 1 KiB, 10 KiB or 100 KiB in UTF-8. Both algorithms
  process the same payload as either text or pre-encoded bytes. HMAC key
  generation happens once per trial outside the timed methods. The text
  path includes UTF-8 encoding. Results go to `fingerprint-N.json`.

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
The per-thread rate is the reciprocal of mean time per operation. The GC
profiler reports normalized JVM allocations. Neither figure measures server
capacity. Use the same JDK, heap, machine and settings for both runs. Repeat a
suspected regression across fresh forks and check the raw samples before drawing
conclusions. CI checks the scenarios without making noisy timing comparisons.

See the [Steam Deck baseline and methodology](../docs/guide/benchmarks.md).
