#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
warmups=4
threads=1
suite=${1:-pipeline}
case "${1:-pipeline}" in
    pipeline) pattern='(Pipeline|Telemetry)Benchmark\.' ;;
    memory) pattern='MemoryBenchmark\.' ;;
    openapi) pattern='OpenApiBenchmark\.' ;;
    fingerprint)
        pattern='FingerprintBenchmark\.'
        threads=${2:-1}
        if [[ ! "$threads" =~ ^[1-9][0-9]*$ ]]; then
            echo "Thread count must be a positive integer" >&2
            exit 2
        fi
        suite="fingerprint-$threads"
        ;;
    postgres)
        pattern='PostgresBenchmark\.'
        # Allow JDBC and jOOQ to warm up across enough database round trips.
        warmups=10
        ;;
    *) echo "Usage: $0 [pipeline|memory|postgres|openapi|fingerprint [threads]]" >&2; exit 2 ;;
esac

exec java -cp 'benchmarks/target/classes:benchmarks/target/dependency/*' org.openjdk.jmh.Main \
    "$pattern" -foe true -t "$threads" -f 2 -wi "$warmups" -w 1s -i 5 -r 1s -bm avgt -tu ns \
    -jvmArgs '-Xms512m -Xmx512m' -prof gc -rf json -rff "benchmarks/target/$suite.json"
