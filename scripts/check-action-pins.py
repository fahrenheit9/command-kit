"""Require immutable external references in workflow jobs and steps."""

import re
import sys
from pathlib import Path

import yaml


def check_pins():
    errors = []

    for path in sorted(Path(".github/workflows").glob("*.y*ml")):
        workflow = yaml.safe_load(path.read_text())

        for name, job in workflow["jobs"].items():
            for item in [job, *job.get("steps", [])]:
                ref = item.get("uses")

                if ref is None or ref.startswith("./"):
                    continue

                if not re.fullmatch(r"[^@]+@[0-9a-f]{40}", ref):
                    errors.append(f"{path} ({name}): pin {ref} to a full commit SHA")

    if errors:
        sys.exit("\n".join(errors))


if __name__ == "__main__":
    check_pins()
