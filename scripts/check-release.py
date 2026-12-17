"""Validate a stable release and print its GitHub release notes."""

import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
NS = {"m": "http://maven.apache.org/POM/4.0.0"}
NUMBER = r"(?:0|[1-9][0-9]*)"


def validate(root, tag, branches):
    match = re.fullmatch(rf"v({NUMBER}\.{NUMBER})\.{NUMBER}", tag)
    if not match:
        raise ValueError("Expected a stable tag such as v0.1.0")

    if not {"origin/main", f"origin/maintenance/{match[1]}"}.intersection(branches):
        raise ValueError("The tag must be on main or the matching maintenance branch")

    version = tag[1:]
    pom = ET.parse(root / "pom.xml")
    if pom.findtext("m:version", namespaces=NS) != version:
        raise ValueError("The tag must match the stable root POM version")

    if pom.findtext("m:groupId", namespaces=NS) != "ovh.fahrenheit.commandkit":
        raise ValueError("Unexpected Maven groupId")

    if pom.findtext("m:properties/m:github.owner", namespaces=NS) != "fahrenheit9":
        raise ValueError("Unexpected GitHub owner")

    for module in pom.findall(".//m:modules/m:module", NS):
        child = ET.parse(root / module.text / "pom.xml")
        parent = child.findtext("m:parent/m:version", namespaces=NS)
        if parent != version or child.findtext("m:version", version, NS) != version:
            raise ValueError(f"Version mismatch in {module.text}")

    changelog = (root / "CHANGELOG.md").read_text()
    sections = re.split(r"^## ", changelog, flags=re.MULTILINE)[1:]
    notes = [section.partition("\n")[2].strip() for section in sections
             if section.startswith(version + "\n")]
    if len(notes) != 1 or not notes[0]:
        raise ValueError(f"Provide one nonempty changelog section headed '## {version}'")

    return notes[0]


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit("Usage: python3 scripts/check-release.py vX.Y.Z")

    branches = subprocess.check_output(
        ["git", "branch", "-r", "--contains", "HEAD", "--format=%(refname:short)"],
        text=True,
    ).splitlines()

    try:
        print(validate(ROOT, sys.argv[1], branches))
    except ValueError as error:
        sys.exit(str(error))
