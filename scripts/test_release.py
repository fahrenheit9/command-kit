"""Exercise release checks against a temporary Maven reactor."""

import re
import runpy
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET
import tempfile
import unittest
from pathlib import Path

validate = runpy.run_path(str(Path(__file__).with_name("check-release.py")))["validate"]


class DocumentationAssertions:

    def check_examples(self, root, stable, snapshot):
        source = (root / "README.md").read_text()
        self.assertEqual(re.findall(r"<version>(.*?)</version>", source), [stable, snapshot])
        starter = "command-spring-starter" if stable.startswith("0.7.") else "writ-spring-boot-starter"
        self.assertIn(f"/{starter}/{stable}", source)
        self.assertIn(f"/writ/tree/v{stable}", source)


class DocumentationTest(DocumentationAssertions, unittest.TestCase):

    def test_documented_versions_match_reactor_and_changelog(self):
        root = Path(__file__).resolve().parents[1]
        reactor = ET.parse(root / "pom.xml").findtext("{*}version")
        changelog = (root / "CHANGELOG.md").read_text()
        stable = re.search(r"^## (\d+\.\d+\.\d+)$", changelog, re.MULTILINE)[1]
        snapshot = reactor.removesuffix("-SNAPSHOT") + "-SNAPSHOT"
        if not reactor.endswith("-SNAPSHOT"):
            self.assertEqual(stable, reactor)

        self.check_examples(root, stable, snapshot)


class PublicationModelTest(unittest.TestCase):

    root = Path(__file__).resolve().parents[1]

    def test_core_has_no_inherited_framework_or_production_dependencies(self):
        parent = ET.parse(self.root / "pom.xml")
        self.assertIsNone(parent.find("{*}parent"))

        for module in (".", "writ-core"):
            with self.subTest(module=module):
                pom = ET.parse(self.root / module / "pom.xml")
                for dependency in pom.findall("{*}dependencies/{*}dependency"):
                    self.assertEqual(dependency.findtext("{*}scope"), "test",
                                     dependency.findtext("{*}artifactId"))
                for managed in pom.findall("{*}dependencyManagement/{*}dependencies/{*}dependency"):
                    self.assertNotEqual(managed.findtext("{*}groupId"), "org.springframework.boot")

    def test_benchmarks_are_opt_in_and_never_published(self):
        root = ET.parse(self.root / "pom.xml")
        modules = [module.text for module in root.findall("{*}modules/{*}module")]
        self.assertNotIn("benchmarks", modules)
        profiles = [profile.findtext("{*}id") for profile in root.findall("{*}profiles/{*}profile")
                    if any(m.text == "benchmarks" for m in profile.findall("{*}modules/{*}module"))]
        self.assertEqual(profiles, ["benchmarks"])
        bench = ET.parse(self.root / "benchmarks/pom.xml")
        for flag in ("maven.deploy.skip", "central.publishing.skip"):
            self.assertEqual(bench.findtext("{*}properties/{*}" + flag), "true")
        for module in [".", *modules]:
            pom = ET.parse(self.root / module / "pom.xml")
            self.assertNotIn("org.openjdk.jmh", [group.text for group in pom.findall(".//{*}groupId")])

    def test_legacy_relocations_target_the_parent_and_all_seven_libraries(self):
        root = ET.parse(self.root / "pom.xml")
        version = root.findtext("{*}version")
        modules = {m.text for m in root.findall("{*}modules/{*}module") if m.text.startswith("writ-")}
        modules.add(root.findtext("{*}artifactId"))
        legacy = [m.text for m in root.findall(".//{*}module") if m.text.startswith("relocations/")]
        self.assertEqual(len(legacy), 8)
        targets = set()
        for directory in legacy:
            pom = ET.parse(self.root / directory / "pom.xml")
            self.assertEqual(pom.findtext("{*}packaging"), "pom")
            self.assertEqual(pom.findtext("{*}groupId"), "ovh.fahrenheit.commandkit")
            self.assertEqual(pom.findtext("{*}artifactId"), Path(directory).name)
            self.assertEqual(pom.findtext("{*}parent/{*}version"), version)
            relocation = pom.find("{*}distributionManagement/{*}relocation")
            self.assertEqual(relocation.findtext("{*}groupId"), "ovh.fahrenheit.writ")
            targets.add(relocation.findtext("{*}artifactId"))
        self.assertEqual(targets, modules)

    def test_examples_are_excluded_from_snapshot_and_release_deployment(self):
        for module in ET.parse(self.root / "pom.xml").findall("{*}modules/{*}module"):
            if module.text.startswith("examples/"):
                with self.subTest(module=module.text):
                    pom = ET.parse(self.root / module.text / "pom.xml")
                    for flag in ("maven.deploy.skip", "central.publishing.skip"):
                        self.assertEqual(pom.findtext("{*}properties/{*}" + flag), "true", flag)


class ReleaseTest(unittest.TestCase):

    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        (self.root / "core").mkdir()
        self.child = self.root / "core/pom.xml"
        self.child.write_text("""
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <parent><version>1.2.3</version></parent>
        </project>""")
        (self.root / "pom.xml").write_text("""
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <groupId>ovh.fahrenheit.writ</groupId>
            <version>1.2.3</version>
            <properties><github.owner>fahrenheit9</github.owner></properties>
            <modules><module>core</module></modules>
        </project>""")
        self.log = self.root / "CHANGELOG.md"
        self.log.write_text("## Unreleased\nNext\n## 1.2.3\nFix\n## 1.2.2\nOld")

    def test_isolated_notes_on_both_lines(self):
        for branch in ["origin/main", "origin/maintenance/1.2"]:
            self.assertEqual(validate(self.root, "v1.2.3", [branch]), "Fix")

    def test_wrong_line(self):
        with self.assertRaisesRegex(ValueError, "branch"):
            validate(self.root, "v1.2.3", ["origin/maintenance/1.20"])

    def test_invalid_tags(self):
        for tag in ["v1.2.3-SNAPSHOT", "v01.2.3", "1.2.3", "v1.2.4"]:
            with self.subTest(tag=tag), self.assertRaises(ValueError):
                validate(self.root, tag, ["origin/main"])

    def test_inconsistent_module(self):
        self.child.write_text(self.child.read_text().replace("1.2.3", "1.2.4"))
        with self.assertRaisesRegex(ValueError, "core"):
            validate(self.root, "v1.2.3", ["origin/main"])

    def test_incomplete_notes(self):
        for content in ["## Unreleased", "## 1.2.3\n", "## 1.2.3\nA\n## 1.2.3\nB"]:
            self.log.write_text(content)
            with self.assertRaisesRegex(ValueError, "changelog"):
                validate(self.root, "v1.2.3", ["origin/main"])


class PreparationTest(DocumentationAssertions, unittest.TestCase):

    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)

        for name in ("pom.xml", "README.md", "scripts/set-version.py",
                     "scripts/check-release.py", "scripts/prepare-release.py"):
            self.copy(name)

        for module in ET.parse(self.root / "pom.xml").findall(".//{*}modules/{*}module"):
            self.copy(f"{module.text}/pom.xml")

        self.log = self.root / "CHANGELOG.md"
        self.log.write_text("# Changelog\n\n## Unreleased — 1.2.3\n\n### Fixed\n\n- Replay\n\n## 1.2.2\n\nOlder\n")
        self.script = [sys.executable, "scripts/prepare-release.py"]
        self.run_command(sys.executable, "scripts/set-version.py", "1.2.3-SNAPSHOT")
        self.run_command("git", "init", "-q", "-b", "main")
        self.run_command("git", "config", "user.name", "Release test")
        self.run_command("git", "config", "user.email", "test@example.invalid")
        self.run_command("git", "add", ".")
        self.run_command("git", "commit", "-qm", "fix: restore replay")

    def test_release_and_advance_an_entire_reactor(self):
        self.run_command(*self.script, "prepare", "main", "1.2.3", "1.3.0-SNAPSHOT")
        self.assertEqual(validate(self.root, "v1.2.3", ["origin/main"]), "### Fixed\n\n- Replay")

        self.check_examples(self.root, "1.2.3", "1.2.3-SNAPSHOT")

        self.run_command(*self.script, "advance", "main", "1.2.3", "1.3.0-SNAPSHOT")
        self.check_examples(self.root, "1.2.3", "1.3.0-SNAPSHOT")
        self.assertIn("## Unreleased — 1.3.0\n\n## 1.2.3", self.log.read_text())
        self.assertIn("## 1.2.2\n\nOlder", self.log.read_text())
        for path in self.root.rglob("pom.xml"):
            self.assertIn("1.3.0-SNAPSHOT", path.read_text())

    def test_backport_generates_notes_since_last_release(self):
        self.run_command("git", "tag", "v1.2.2")
        self.run_command("git", "commit", "--allow-empty", "-qm", "fix: handle retries")
        self.log.write_text("# Changelog\n\n## Unreleased\n\n## 1.2.2\n\nOlder\n")

        self.run_command(*self.script, "prepare", "maintenance/1.2", "1.2.3", "1.2.4-SNAPSHOT")

        self.assertEqual(validate(self.root, "v1.2.3", ["origin/maintenance/1.2"]), "- fix: handle retries")

    def test_rejects_existing_tag_without_changing_files(self):
        self.run_command("git", "tag", "v1.2.3")
        result = self.run_command(*self.script, "prepare", "main", "1.2.3", "1.3.0-SNAPSHOT", check=False)

        self.assertIn("already exists", result.stderr)
        self.assertEqual(self.run_command("git", "status", "--porcelain").stdout, "")

    def test_rejects_wrong_line_or_version_before_editing(self):
        cases = [
            ("feature/test", "1.2.3", "1.3.0-SNAPSHOT"),
            ("maintenance/1.1", "1.2.3", "1.2.4-SNAPSHOT"),
            ("maintenance/1.2", "1.2.3", "1.3.0-SNAPSHOT"),
            ("main", "1.2.4", "1.3.0-SNAPSHOT"),
            ("main", "1.2.3", "1.2.3-SNAPSHOT"),
            ("main", "1.2.3", "1.2.2-SNAPSHOT"),
            ("main", "1.2.3", "1.3.0"),
            ("main", "v1.2.3", "1.3.0-SNAPSHOT"),
        ]
        for branch, release, upcoming in cases:
            with self.subTest(branch=branch, release=release, upcoming=upcoming):
                result = self.run_command(*self.script, "prepare", branch, release, upcoming, check=False)

                self.assertNotEqual(result.returncode, 0)
                self.assertEqual(self.run_command("git", "status", "--porcelain").stdout, "")

    def copy(self, name):
        target = self.root / name
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(Path(__file__).resolve().parents[1] / name, target)

    def run_command(self, *args, check=True):
        return subprocess.run(args, cwd=self.root, capture_output=True, text=True, check=check)


if __name__ == "__main__":
    unittest.main()
