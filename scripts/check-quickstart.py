"""Compile and run the documented Maven and Gradle consumers outside the reactor."""

import re
import subprocess
import sys
import tempfile
from pathlib import Path
from xml.etree import ElementTree

root = Path(__file__).resolve().parents[1]
guides = root / "docs/guide"
installation = (guides / "installation.md").read_text()
quickstart = (guides / "quickstart.md").read_text()
stable = re.search(r"<version>(.*?)</version>", (root / "README.md").read_text())[1]
local = "--reactor" in sys.argv
version = ElementTree.parse(root / "pom.xml").findtext("{*}version") if local else stable
if local:
    subprocess.run(["mvn", "-B", "-ntp", "-pl", "command-spring-starter", "-am", "-DskipTests", "install"],
                   cwd=root, check=True)

pom = re.search(r"```xml\n(<project .*?)\n```", installation, re.S)[1]
gradle = re.search(r"```kotlin\n(.*?)\n```", installation, re.S)[1]
if local:
    gradle = gradle.replace("    mavenCentral()", """    mavenLocal {
        content { includeGroup("ovh.fahrenheit.commandkit") }
    }
    mavenCentral()""")
gateway, plain = re.findall(r"```java\n(.*?)\n```", quickstart, re.S)
demo = re.search(r"^<<< (.*LocalBusDemo.java)$", quickstart, re.M)[1]
package = "ovh.fahrenheit.commandkit.local"


def check(directory, command, expected):
    print("Running", *command, "against", version, flush=True)
    result = subprocess.run(command, cwd=directory, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    if result.returncode or any(text not in result.stdout for text in expected):
        raise SystemExit(result.stdout + "\nQuick start failed or expected output missing")


for boot in (True, False):
    artifact = "command-spring-starter" if boot else "command-core"
    with tempfile.TemporaryDirectory() as directory:
        project = Path(directory)
        sources = project / "src/main/java"
        sources.mkdir(parents=True)
        if boot:
            folder = sources / package.replace(".", "/")
            folder.mkdir(parents=True)
            (folder / "LocalBusDemo.java").write_text((guides / demo).read_text())
            (folder / "GatewayCheck.java").write_text(gateway)
            entries = [package + ".LocalBusDemo", package + ".GatewayCheck"]
        else:
            (sources / "Hello.java").write_text(plain)
            entries = ["Hello"]

        for filename, build in [("pom.xml", pom), ("build.gradle.kts", gradle)]:
            (project / filename).write_text(build.replace("__STABLE__", version).replace("command-spring-starter", artifact))
        (project / "settings.gradle.kts").write_text('rootProject.name = "hello-commands"\n')

        for entry in entries:
            expected = ["Hello, Ada!"]
            if entry.endswith("GatewayCheck"):
                expected.extend(["Blank name rejected", "Command ID: "])
            check(project, ["mvn", "-B", "-ntp", "compile", "exec:java", "-Dexec.mainClass=" + entry], expected)
            args = [] if entry.endswith("LocalBusDemo") else ["-Pentry=" + entry]
            check(project, ["gradle", "--console=plain", "run", *args], expected)
