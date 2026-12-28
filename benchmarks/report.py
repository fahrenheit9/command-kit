"""Summarize JMH average-time runs and optionally compare two result directories."""

import argparse
import json
from pathlib import Path


def load(path):
    rows = {}
    for entry in json.loads(path.read_text()):
        metric = entry["primaryMetric"]
        allocation = entry["secondaryMetrics"]["gc.alloc.rate.norm"]
        if metric["scoreUnit"] != "ns/op" or allocation["scoreUnit"] != "B/op":
            raise ValueError(f"Unexpected units in {path}")
        name = ".".join(entry["benchmark"].split(".")[-2:])
        for key, value in sorted(entry.get("params", {}).items()):
            name += f" {key}={value}"
        if name in rows:
            raise ValueError(f"Duplicate measurement for {name}")
        rows[name] = (metric["score"], metric["scoreError"], allocation["score"])
    if not rows:
        raise ValueError(f"No measurements in {path}")
    return rows


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("suite", choices=["pipeline", "memory", "postgres"])
    parser.add_argument("--results", type=Path, default=Path(__file__).parent / "target")
    parser.add_argument("--reference", type=Path)
    args = parser.parse_args()
    file = args.suite + ".json"
    results = load(args.results / file)
    reference = load(args.reference / file) if args.reference else {}
    if reference and reference.keys() != results.keys():
        parser.error("The reference and current run must contain the same scenarios")

    print(f"{'Scenario':52} {'ns/op':>12} {'± 99.9%':>11} {'est. ops/s':>15} {'B/op':>10} {'Δ time':>9}")
    for name, (ns, error, allocated) in results.items():
        delta = f"{ns / reference[name][0] - 1:+.1%}" if reference else ""
        print(f"{name:52} {ns:12.3f} {error:11.3f} {1e9 / ns:15,.0f} {allocated:10.1f} {delta:>9}")


if __name__ == "__main__":
    main()
