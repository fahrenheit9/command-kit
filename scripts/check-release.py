"""Reject incomplete release metadata before contacting Maven Central."""

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

root = ET.parse(Path(__file__).resolve().parents[1] / "pom.xml").getroot()
ns = {"m": "http://maven.apache.org/POM/4.0.0"}
version = root.findtext("m:version", namespaces=ns)
group = root.findtext("m:groupId", namespaces=ns)
owner = root.findtext("m:properties/m:github.owner", namespaces=ns)

if len(sys.argv) != 2 or not re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9.]+)?", sys.argv[1]):
    sys.exit("Expected a release tag such as v0.1.0")

if sys.argv[1] != "v" + version or "SNAPSHOT" in version:
    sys.exit("The release tag must match the non-SNAPSHOT POM version")

if owner == "YOUR_GITHUB_USERNAME" or group == "dev.commandkit":
    sys.exit("Configure the GitHub owner and a verified Maven Central groupId first")

print("Release metadata is ready")
