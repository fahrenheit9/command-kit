"""Generate the public API reference alongside the VitePress guides."""

import shutil
import subprocess
from pathlib import Path
from xml.etree import ElementTree

root = Path(__file__).resolve().parents[1]
modules = ElementTree.parse(root / "pom.xml").findall("{*}modules/{*}module")
libraries = [module.text for module in modules if module.text.startswith("command-")]
output = root / "target/reports/apidocs"
if output.exists():
    shutil.rmtree(output)

subprocess.run([
    "mvn", "-B", "-ntp", "-pl", ",".join([".", *libraries]),
    "-DskipTests", "-DdetectJavaApiLink=false", "-Ddoclint=all,-missing",
    "-DexcludePackageNames=*.internal",
    "org.apache.maven.plugins:maven-javadoc-plugin:3.12.0:aggregate",
], cwd=root, check=True)

destination = root / "docs/public/javadoc"
if destination.exists():
    shutil.rmtree(destination)
shutil.copytree(output, destination)
