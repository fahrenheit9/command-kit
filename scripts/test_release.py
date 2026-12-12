"""Exercise release checks against a temporary Maven reactor."""

import runpy
import tempfile
import unittest
from pathlib import Path

validate = runpy.run_path(str(Path(__file__).with_name("check-release.py")))["validate"]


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
            <groupId>ovh.fahrenheit.commandkit</groupId>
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


if __name__ == "__main__":
    unittest.main()
