"""Rehearse two releases and a development deployment without publishing."""

from pathlib import Path
from shutil import copyfile
import tempfile
import unittest
from zipfile import ZipFile

from docs_site import ROOT, assemble, asset_name, build, legacy_page


def contents(directory):
    return {path.relative_to(directory): path.read_bytes() for path in directory.rglob("*") if path.is_file()}


class PagesTest(unittest.TestCase):

    def test_legacy_pages_preserve_coordinates_and_rebase_navigation(self):
        self.assertEqual(asset_name("0.7.2"), "command-kit-docs.zip")
        self.assertEqual(asset_name("0.8.0"), "writ-docs.zip")
        source = (b'"/command-kit/0.7.1/".slice(13);location.pathname.slice(19);'
                  b'fetch("/command-kit/versions.json");ovh.fahrenheit.commandkit')
        self.assertEqual(legacy_page(source, "/command-kit/0.7.1/"),
                         b'"/writ/0.7.1/".slice(6);location.pathname.slice(12);'
                         b'fetch("/writ/versions.json");ovh.fahrenheit.commandkit')

    def test_release_history(self):
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            bundles = folder / "bundles"
            bundles.mkdir()
            copyfile(ROOT / "target/bundles/dev.zip", bundles / "dev.zip")
            self.assertIsNone(assemble(bundles, folder / "preview")["stable"])

            build(bundles / "0.9.0.zip", "0.9.0")
            first = folder / "first"
            self.assertEqual(assemble(bundles, first)["stable"], "0.9.0")

            build(bundles / "0.10.0.zip", "0.10.0")
            second = folder / "second"
            manifest = assemble(bundles, second)
            self.assertEqual(manifest["releases"], ["0.10.0", "0.9.0"])
            self.assertEqual(manifest["stable"], "0.10.0")
            self.assertIn("blob/v0.9.0/docs/adr/", (second / "0.9.0/javadoc/ovh/fahrenheit/writ/core/CommandGateway.html").read_text())
            self.assertEqual(contents(first / "0.9.0"), contents(second / "0.9.0"))
            self.assertIn("0.10.0", (second / "guide/quickstart.html").read_text())
            self.assertIn("guide/quickstart.html", manifest["pages"]["dev/"])

            with ZipFile(bundles / "dev.zip", "a") as archive:
                archive.writestr("edition/update.txt", "development update")
            third = folder / "third"
            assemble(bundles, third)
            self.assertTrue((third / "dev/update.txt").exists())
            for release in manifest["releases"]:
                self.assertEqual(contents(second / release), contents(third / release))
            self.assertEqual((third / "index.html").read_bytes(), (second / "index.html").read_bytes())

            (bundles / "0.9.0.zip").rename(bundles / "0.9.1.zip")
            with self.assertRaisesRegex(ValueError, "version mismatch"):
                assemble(bundles, folder / "mismatch")


if __name__ == "__main__":
    unittest.main()
