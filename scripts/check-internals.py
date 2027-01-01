"""Check production bytecode for dependencies on Writ internals after Maven verify."""

import re
import subprocess
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PREFIX = "ovh.fahrenheit.writ."

# Outer classes own their nested implementation classes.
ALLOWED = {
    "core.CommandBusBuilder": {"core.internal.CommandDispatcher"},
    "spring.CommandHandlerScanner": {
        "core.internal.CommandDispatcher",
        "spring.internal.CommandMethods",
        "spring.internal.CommandSecuritySettings",
    },
    "spring.CommandGatewayConfiguration": {"spring.internal.GatewayPolicySettings"},
    "spring.web.CommandController": {"spring.web.internal.CommandHttpResult"},
    "spring.openapi.CommandOpenApi": {"spring.web.internal.CommandHttpResult"},
    "spring.EnableWrit": {"spring.internal.LegacySettings"},
    "starter.WritWebAutoConfiguration": {"spring.internal.LegacySettings"},
    "starter.WritAutoConfiguration": {
        "spring.internal.LegacySettings",
        "spring.internal.CommandMethods",
        "spring.internal.CommandSecuritySettings",
        "spring.internal.GatewayPolicySettings",
    },
}


def dependencies(paths):
    output = subprocess.check_output([
        "jdeps", "--multi-release", "21", "-verbose:class", "-filter:none", *paths,
    ], text=True)
    for line in output.splitlines():
        parts = line.split()
        if len(parts) < 3 or parts[1] != "->" or not parts[2].startswith(PREFIX):
            continue
        source, target = (name.removeprefix(PREFIX).split("$")[0] for name in (parts[0], parts[2]))
        if ".internal." in target and source != target:
            yield source, target


def main():
    pom = ET.parse(ROOT / "pom.xml")
    version = pom.findtext("{*}version")
    reactor = [m.text for m in pom.findall("{*}modules/{*}module")]
    modules = [m for m in reactor if m.startswith("writ-")]
    examples = [ROOT / m / "target/classes" for m in reactor if m.startswith("examples/")]
    jars = [ROOT / module / "target" / f"{module}-{version}.jar" for module in modules]
    paths = jars + examples
    for path in paths:
        if not path.exists():
            raise SystemExit(f"Run Maven verify first. Missing {path}")

    actual = set(dependencies(paths))
    # jdeps omits class literals in annotations such as @Conditional.
    for module in reactor:
        sources = ROOT / module / "src/main/java"
        for path in sources.rglob("*.java"):
            owner = ".".join(path.relative_to(sources).with_suffix("").parts).removeprefix(PREFIX)
            for name in re.findall(r"^import ([\w.]+\.internal\.\w+);", path.read_text(), re.MULTILINE):
                if name.startswith(PREFIX):
                    actual.add((owner, name.removeprefix(PREFIX)))
    expected = {(source, target) for source, targets in ALLOWED.items() for target in targets}
    if actual != expected:
        errors = [f"Unexpected internal dependency: {a} -> {b}" for a, b in sorted(actual - expected)]
        errors.extend(f"Unused exception: {a} -> {b}" for a, b in sorted(expected - actual))
        raise SystemExit("\n".join(errors))
    print(f"Checked {len(actual)} internal dependencies across {len(jars)} libraries and {len(examples)} examples")


if __name__ == "__main__":
    main()
