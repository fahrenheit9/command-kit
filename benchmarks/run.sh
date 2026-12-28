#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
warmups=4
case "${1:-pipeline}" in
    pipeline) pattern='(Pipeline|Telemetry)Benchmark\.' ;;
    memory) pattern='MemoryBenchmark\.' ;;
    postgres)
        pattern='PostgresBenchmark\.'
        # Allow JDBC and jOOQ to warm up across enough database round trips.
        warmups=10
        ;;
    *) echo "Usage: $0 [pipeline|memory|postgres]" >&2; exit 2 ;;
esac

exec java -cp 'benchmarks/target/classes:benchmarks/target/dependency/*' org.openjdk.jmh.Main \
    "$pattern" -foe true -t 1 -f 2 -wi "$warmups" -w 1s -i 5 -r 1s -bm avgt -tu ns \
    -jvmArgs '-Xms512m -Xmx512m' -prof gc -rf json -rff "benchmarks/target/${1:-pipeline}.json"
