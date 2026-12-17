"""Generate the README badge beside the published JaCoCo report."""

import sys
import xml.etree.ElementTree as ET
from pathlib import Path

directory = Path(sys.argv[1])
report = ET.parse(directory / "jacoco.xml")
counter = report.find("counter[@type='LINE']")
if counter is None:
    raise SystemExit("Missing aggregate line coverage")

covered = int(counter.attrib["covered"])
total = covered + int(counter.attrib["missed"])
if total == 0:
    raise SystemExit("No lines measured")

value = f"{100 * covered / total:.2f}%"
(directory / "badge.svg").write_text(f'''<svg xmlns="http://www.w3.org/2000/svg" width="124" height="20"
     role="img" aria-label="Line coverage: {value}">
  <title>Line coverage: {value}</title>
  <rect width="124" height="20" rx="3" fill="#555"/>
  <path d="M66 0h55q3 0 3 3v14q0 3-3 3H66z" fill="#167747"/>
  <g fill="#fff" font-family="Verdana,DejaVu Sans,sans-serif" font-size="11" text-anchor="middle">
    <text x="33" y="14">coverage</text>
    <text x="95" y="14">{value}</text>
  </g>
</svg>
''', encoding="utf-8")
