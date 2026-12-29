"""Advisory comparison of released and reactor JARs. Never enforce a release policy."""

import hashlib
import html
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET

BASE = Path(__file__).resolve().parent
TARGET = BASE / "target"
REPORT = TARGET / "report"
CENTRAL = "https://repo.maven.apache.org/maven2"
TOOL = "com/github/siom79/japicmp/japicmp/0.23.1/japicmp-0.23.1-jar-with-dependencies.jar"
TOOL_SHA = "f2300a8531b68e25b678247874a1eae13a07d6842a4a1236845481fc90c5c6c7"


def download(path, digest):
    jar = TARGET / Path(path).name
    if not jar.exists():
        subprocess.run(["curl", "-fsSL", "--retry", "2", "--max-time", "45",
                        f"{CENTRAL}/{path}", "-o", jar], check=True)
    if hashlib.sha256(jar.read_bytes()).hexdigest() != digest:
        jar.unlink()
        raise ValueError(f"Checksum mismatch for {jar.name}")
    return jar


def compare(tool, old, new, output, old_path, new_path):
    xml = output.with_suffix(".xml")
    subprocess.run([
        "java", "-jar", tool, "--old", old, "--new", new,
        "--old-classpath", old_path, "--new-classpath", new_path,
        "--only-modified", "--exclude", "ovh.fahrenheit.commandkit.*.internal.*",
        "--xml-file", xml, "--html-file", output.with_suffix(".html"),
    ], check=True, timeout=90)
    document = ET.parse(xml)
    if document.getroot().tag != "japicmp" or document.find("classes") is None:
        raise ValueError(f"Unexpected comparison report for {new}")
    classes = document.findall("classes/class")
    binary = sum(c.attrib["binaryCompatible"] == "false" for c in classes)
    source = sum(c.attrib["sourceCompatible"] == "false" for c in classes)
    return len(classes), binary, source


def write_badge(folder, message, color):
    label = "API compatibility"
    width = 8 * len(message) + 16
    svg = f"""<svg xmlns="http://www.w3.org/2000/svg" width="{112 + width}" height="20" role="img">
  <title>{label} · {message}</title>
  <rect width="112" height="20" fill="#555"/>
  <rect x="112" width="{width}" height="20" fill="{color}"/>
  <g fill="white" text-anchor="middle" font-family="Verdana,sans-serif" font-size="11">
    <text x="56" y="14">{label}</text>
    <text x="{112 + width // 2}" y="14">{message}</text>
  </g>
</svg>"""
    (folder / "badge.svg").write_text(svg)


def publish(source, destination):
    required = ("index.html", "badge.svg", "summary.md")
    if all((source / name).is_file() for name in required):
        shutil.copytree(source, destination)
        return

    destination.mkdir(parents=True, exist_ok=True)
    write_badge(destination, "unavailable", "#64748b")
    (destination / "index.html").write_text("""<!doctype html>
<html lang="en"><meta charset="utf-8"><title>Public API advisory</title>
<h1>Report unavailable</h1>
<p>The comparison was unavailable when this site was published.
See <a href="https://github.com/fahrenheit9/command-kit/actions/workflows/ci.yml">Verify on main</a>
for the latest job summary and artifacts.</p></html>""")


def write_report(version, candidate, rows):
    title = f"Public API advisory · {version} → {candidate}"
    note = ("Counts are affected types. A dash means no comparison. "
            "External dependencies use the current reactor classpath. "
            "HTTP and behavioral compatibility require separate tests.")
    headings = ["Module", "Status", "Reported types", "Binary breaks", "Source breaks"]
    summary = [f"## {title}", note, "", " | ".join(headings), " | ".join(["---"] * len(headings))]
    page = ['<!doctype html><meta charset="utf-8">', f"<title>{title}</title>",
            '<style>body{font:16px system-ui;margin:3rem}td,th{padding:.6rem;text-align:left;border-bottom:1px solid #ccc}</style>',
            f"<h1>{title}</h1><p>{note}</p><table><tr>", *[f"<th>{h}</th>" for h in headings], "</tr>"]
    for module, (status, counts) in sorted(rows.items()):
        values = [status, *map(str, counts or ("—", "—", "—"))]
        summary.append(" | ".join([module, *values]))
        label = f'<a href="{module}.html">{module}</a>' if counts else module
        page.extend([f"<tr><td>{label}</td>", *[f"<td>{html.escape(v)}</td>" for v in values], "</tr>"])
    (REPORT / "index.html").write_text("\n".join(page + ["</table>"]))
    statuses = [status for status, _ in rows.values()]
    flagged = statuses.count("Review") + statuses.count("Removed module")
    if set(statuses) - {"Compared", "Review", "Removed module", "New module"}:
        write_badge(REPORT, "incomplete", "#64748b")
    elif flagged:
        write_badge(REPORT, f"{flagged} module{'s' if flagged != 1 else ''} flagged", "#92400e")
    else:
        write_badge(REPORT, "no breaks detected", "#167747")
    message = "\n".join(summary) + "\n"
    (REPORT / "summary.md").write_text(message)
    print(message)


def main(classpath):
    REPORT.mkdir(parents=True, exist_ok=True)
    baseline = json.loads((BASE / "baseline.json").read_text())
    version = baseline["version"]
    root = ET.parse(BASE.parent / "pom.xml")
    candidate = root.findtext("{*}version")
    modules = {m.text for m in root.findall("{*}modules/{*}module") if m.text.startswith("command-")}
    current = {m: BASE.parent / m / "target" / f"{m}-{candidate}.jar" for m in modules}
    external = [p for p in classpath.split(os.pathsep) if Path(p).is_file() and Path(p) not in current.values()]
    rows = {}
    old = {}
    for module, digest in baseline["modules"].items():
        try:
            old[module] = download(f"ovh/fahrenheit/commandkit/{module}/{version}/{module}-{version}.jar", digest)
        except (OSError, ValueError, subprocess.SubprocessError) as error:
            print(error, file=sys.stderr)
            rows[module] = ("Baseline unavailable", None)

    try:
        tool = download(TOOL, TOOL_SHA)
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        print(error, file=sys.stderr)
        tool = None

    old_path = os.pathsep.join([*external, *map(str, old.values())])
    new_path = os.pathsep.join([*external, *map(str, current.values())])
    for module in sorted(modules | baseline["modules"].keys()):
        if module not in modules:
            rows[module] = ("Removed module", None)
        elif not current[module].is_file():
            rows[module] = ("Candidate unavailable", None)
        elif module not in baseline["modules"]:
            rows[module] = ("New module" if module in baseline["new"] else "Unclassified baseline", None)
        elif module in old:
            if tool is None:
                rows[module] = ("Tool unavailable", None)
                continue
            try:
                counts = compare(tool, old[module], current[module], REPORT / module, old_path, new_path)
                rows[module] = ("Review" if any(counts[1:]) else "Compared", counts)
            except (OSError, ValueError, KeyError, ET.ParseError, subprocess.SubprocessError) as error:
                print(error, file=sys.stderr)
                rows[module] = ("Comparison failed", None)

    write_report(version, candidate, rows)


if __name__ == "__main__":
    if sys.argv[1] == "--publish":
        publish(Path(sys.argv[2]), Path(sys.argv[3]))
    else:
        main(sys.argv[1])
