"""Synchronize the reactor and local installation examples."""

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(__file__).resolve().parents[1]
pom = ET.parse(root / "pom.xml")
old = pom.findtext("{*}version")

if len(sys.argv) != 2 or not re.fullmatch(r"(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){2}(?:-SNAPSHOT)?", sys.argv[1]):
    sys.exit("Expected X.Y.Z or X.Y.Z-SNAPSHOT")

files = [root / "pom.xml"]
files.extend(root / module.text / "pom.xml" for module in pom.findall(".//{*}modules/{*}module"))
updates = {}

for path in files:
    source = path.read_text()
    marker = f"<version>{old}</version>"

    if source.count(marker) != 1:
        sys.exit(f"Expected exactly one {old} version marker in {path}")

    updates[path] = source.replace(marker, marker.replace(old, sys.argv[1]))

target = sys.argv[1]
# VitePress renders the same release and snapshot versions from the README.
path = root / "README.md"
source = path.read_text()
opening, closing = "<version>", "</version>"

if target.endswith("-SNAPSHOT"):
    snapshot = old.removesuffix("-SNAPSHOT") + "-SNAPSHOT"
    markers = [opening + snapshot + closing]
    previous = snapshot
else:
    versions = re.findall(opening + r"(\d+\.\d+\.\d+)" + closing, source)
    if len(versions) != 1:
        sys.exit(f"Expected one stable dependency in {path}")

    previous = versions[0]
    if "<!-- legacy-dependency -->" in source:
        source = re.sub(r"<!-- legacy-dependency -->.*?<!-- end-legacy-dependency -->\n+", "", source, flags=re.S)
        source = source.replace("ovh.fahrenheit.commandkit", "ovh.fahrenheit.writ")
        source = source.replace("command-spring-starter", "writ-spring-boot-starter").replace("command-core", "writ-core")
    markers = [
        opening + previous + closing,
        f"/writ-spring-boot-starter/{previous}",
        f"/writ/tree/v{previous}",
    ]

for marker in markers:
    if source.count(marker) != 1:
        sys.exit(f"Expected exactly one {marker} in {path}")

    source = source.replace(marker, marker.replace(previous, target))

updates[path] = source

for path, content in updates.items():
    path.write_text(content)

print(f"Updated {old} to {sys.argv[1]}")
