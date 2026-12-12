"""Prepare the stable tree or open the next development cycle without pushing refs."""

import re
import runpy
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
checks = runpy.run_path(str(ROOT / "scripts/check-release.py"))
NUMBER = checks["NUMBER"]
VERSION = rf"{NUMBER}\.{NUMBER}\.{NUMBER}"


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT, text=True).strip()


def check_versions(branch, release, next_version):
    if not re.fullmatch(VERSION, release) or not re.fullmatch(VERSION + "-SNAPSHOT", next_version):
        raise ValueError("Expected X.Y.Z and X.Y.Z-SNAPSHOT without a leading v")

    current = tuple(map(int, release.split(".")))
    upcoming = tuple(map(int, next_version.removesuffix("-SNAPSHOT").split(".")))
    if upcoming <= current:
        raise ValueError("The next development version must be higher than the release")

    if branch != "main":
        if branch != "maintenance/" + release.rsplit(".", 1)[0] or upcoming[:2] != current[:2]:
            raise ValueError("Use main or the matching maintenance/X.Y branch for both versions")


def release_changelog(source, release):
    headings = list(re.finditer(r"^## (.+)$", source, re.MULTILINE))
    allowed = {"Unreleased", f"Unreleased — {release}"}
    if not headings or headings[0][1] not in allowed:
        raise ValueError("The first changelog section must be Unreleased for this version")

    if any(h[1] == release or h[1].startswith("Unreleased") for h in headings[1:]):
        raise ValueError("Duplicate release or Unreleased heading in CHANGELOG.md")

    first = headings[0]
    end = headings[1].start() if len(headings) > 1 else len(source)
    notes = source[first.end():end].strip()

    if not notes:
        previous = git("tag", "--merged", "HEAD", "--sort=-version:refname").splitlines()
        tag = next((name for name in previous if re.fullmatch("v" + VERSION, name)), None)
        history = git("log", "--no-merges", "--format=%s", f"{tag}..HEAD" if tag else "HEAD")
        notes = "\n".join(f"- {line}" for line in history.splitlines()
                          if line and not line.startswith("chore(release):"))
        if not notes:
            raise ValueError("No changes to release. Add release notes to CHANGELOG.md")

    return (source[:first.start()] + f"## {release}\n\n{notes}\n\n" + source[end:]).rstrip() + "\n"


def prepare(stage, branch, release, next_version):
    check_versions(branch, release, next_version)
    tag = "v" + release
    changelog = ROOT / "CHANGELOG.md"
    source = changelog.read_text()
    version = ET.parse(ROOT / "pom.xml").findtext("{*}version")

    if stage == "prepare":
        if version != release + "-SNAPSHOT":
            raise ValueError("The release must match the current reactor SNAPSHOT")
        if git("tag", "--list", tag):
            raise ValueError(f"Tag {tag} already exists")
        updated = release_changelog(source, release)
        target = release
    elif stage == "advance":
        checks["validate"](ROOT, tag, ["origin/" + branch])
        if re.search(r"^## Unreleased", source, re.MULTILINE):
            raise ValueError("A development section already exists")
        marker = f"## {release}\n"
        updated = source.replace(marker, f"## Unreleased — {next_version.removesuffix('-SNAPSHOT')}\n\n{marker}", 1)
        target = next_version
    else:
        raise ValueError("Expected prepare or advance")

    subprocess.run([sys.executable, "scripts/set-version.py", target], cwd=ROOT, check=True)
    changelog.write_text(updated)

    if stage == "prepare":
        notes = checks["validate"](ROOT, tag, ["origin/" + branch])
        print(f"Release notes for {tag}\n\n{notes}")


if __name__ == "__main__":
    if len(sys.argv) != 5:
        sys.exit("Usage: prepare-release.py prepare|advance BRANCH X.Y.Z X.Y.Z-SNAPSHOT")

    try:
        prepare(*sys.argv[1:])
    except ValueError as error:
        sys.exit(str(error))
