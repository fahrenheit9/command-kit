"""Check the report-level counters produced by JaCoCo report-aggregate."""

import json
import xml.etree.ElementTree as ET
from pathlib import Path

report = Path("coverage/target/site/jacoco-aggregate/jacoco.xml")
root = ET.parse(report).getroot()
failed = False

minimum = 85

for metric in ("LINE", "BRANCH"):
    counter = root.find(f"counter[@type='{metric}']")
    if counter is None:
        raise SystemExit(f"Missing aggregate {metric} counter in {report}")

    covered = int(counter.attrib["covered"])
    total = covered + int(counter.attrib["missed"])
    if total == 0:
        raise SystemExit(f"No {metric} data in {report}")

    percentage = f"{100 * covered / total:.2f}"
    print(f"{metric}: {covered}/{total} ({percentage}%), minimum {minimum}%")
    if metric == "LINE":
        line_coverage = percentage

    if 100 * covered < minimum * total:
        failed = True

if failed:
    raise SystemExit("Aggregate coverage is below the required minimum.")

badge = {"schemaVersion": 1, "label": "coverage", "message": f"{line_coverage}%", "color": "167747"}
report.with_name("badge.json").write_text(json.dumps(badge) + "\n")
