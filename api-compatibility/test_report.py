"""Check the real comparator and simulate unavailable inputs without network access."""

from contextlib import redirect_stderr, redirect_stdout
from io import StringIO
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import report


def fixture(directory, name, method):
    classes = directory / name
    classes.mkdir()
    sources = []
    for package, type_name in [("core", "Example"), ("core.internal", "Internal")]:
        source = directory / f"{type_name}.java"
        source.write_text(f"""package ovh.fahrenheit.commandkit.{package};

public class {type_name} {{

    {method}
}}
""")
        sources.append(source)
    subprocess.run(["javac", "-d", classes, *sources], check=True)
    jar = directory / f"{name}.jar"
    subprocess.run(["jar", "cf", jar, "-C", classes, "."], check=True)
    return jar


class AdvisoryTest(unittest.TestCase):

    def check_badge(self, folder, message, color):
        self.assertEqual(json.loads((folder / "badge.json").read_text()), {
            "schemaVersion": 1, "label": "API compatibility", "message": message, "color": color,
        })

    def test_removed_public_method_breaks_binary_and_source_but_excludes_internal_types(self):
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            tool = report.TARGET / Path(report.TOOL).name
            old = fixture(folder, "old", "public void execute() {\n    }")
            new = fixture(folder, "new", "")

            self.assertEqual(report.compare(tool, old, old, folder / "clean", old, old), (0, 0, 0))
            self.assertEqual(report.compare(tool, old, new, folder / "break", old, new), (1, 1, 1))
            self.assertIn("execute", (folder / "break.html").read_text())

    def test_missing_inputs_and_tool_failure_remain_informative(self):
        def download(path, digest):
            if "command-missing/" in path or path == report.TOOL:
                raise FileNotFoundError(path)
            return Path(path)

        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            base = root / "api-compatibility"
            base.mkdir()
            output = base / "target/report"
            baseline = {
                "version": "1.0.0",
                "modules": {"command-missing": "a", "command-existing": "b", "command-unbuilt": "c"},
                "new": ["command-new"],
            }
            (base / "baseline.json").write_text(json.dumps(baseline))
            modules = [*baseline["modules"], *baseline["new"], "examples/demo"]
            entries = "".join(f"<module>{module}</module>" for module in modules)
            (root / "pom.xml").write_text(f"<project><version>1.1.0</version><modules>{entries}</modules></project>")
            for module in ("command-missing", "command-existing", "command-new"):
                target = root / module / "target"
                target.mkdir(parents=True)
                (target / f"{module}-1.1.0.jar").touch()

            with patch.object(report, "BASE", base), patch.object(report, "REPORT", output), \
                    patch.object(report, "download", download), redirect_stdout(StringIO()), redirect_stderr(StringIO()):
                report.main("")

            summary = (output / "summary.md").read_text()
            self.assertIn("command-missing | Baseline unavailable | —", summary)
            self.assertIn("command-existing | Tool unavailable | —", summary)
            self.assertIn("command-unbuilt | Candidate unavailable | —", summary)
            self.assertIn("command-new | New module | —", summary)
            self.assertNotIn("examples/", summary)
            self.assertNotIn("Compared", summary)
            self.check_badge(output, "incomplete", "64748b")

    def test_pages_handles_missing_and_complete_reports(self):
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            source = folder / "artifact"
            source.mkdir()
            report.publish(source, folder / "fallback")
            self.check_badge(folder / "fallback", "unavailable", "64748b")
            self.assertIn("Report unavailable", (folder / "fallback/index.html").read_text())

            with patch.object(report, "REPORT", source), redirect_stdout(StringIO()):
                report.write_report("0.5.0", "0.6.0", {"core": ("Compared", (1, 0, 0))})
                self.check_badge(source, "no breaks detected", "167747")
                report.write_report("0.5.0", "0.6.0", {"core": ("Review", (1, 1, 1))})
                (source / "core.html").write_text("API changes")

            report.publish(source, folder / "published")
            self.check_badge(folder / "published", "1 module flagged", "92400e")
            self.assertEqual((folder / "published/core.html").read_text(), "API changes")


if __name__ == "__main__":
    unittest.main()
