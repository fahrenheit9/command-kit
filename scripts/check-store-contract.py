"""Run the published test API in a parentless project outside the Maven reactor."""

from pathlib import Path
from shutil import copytree
from subprocess import run
from tempfile import TemporaryDirectory
from xml.etree import ElementTree as ET

root = Path(__file__).resolve().parents[1]
module = root / "command-store-testkit"
parent = ET.parse(root / "pom.xml")
version = parent.findtext("{*}version")
junit = ET.parse(module / "pom.xml").findtext("{*}properties/{*}contract.junit.version")
surefire = parent.findtext("{*}properties/{*}surefire.version")
maven = ["mvn", "-B", "-ntp"]

run([*maven, "-pl", "command-store-testkit", "-am", "-DskipTests", "install"], cwd=root, check=True)

with TemporaryDirectory() as directory:
    project = Path(directory)
    copytree(module / "src/test/java", project / "src/test/java")
    (project / "pom.xml").write_text(f"""<project>
    <modelVersion>4.0.0</modelVersion>
    <groupId>example</groupId>
    <artifactId>store-consumer</artifactId>
    <version>1</version>
    <properties>
        <maven.compiler.release>21</maven.compiler.release>
    </properties>
    <dependencies>
        <dependency>
            <groupId>ovh.fahrenheit.commandkit</groupId>
            <artifactId>command-store-testkit</artifactId>
            <version>{version}</version>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>ovh.fahrenheit.commandkit</groupId>
            <artifactId>command-test</artifactId>
            <version>{version}</version>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.junit.jupiter</groupId>
            <artifactId>junit-jupiter-engine</artifactId>
            <version>{junit}</version>
            <scope>test</scope>
        </dependency>
    </dependencies>
    <build>
        <plugins>
            <plugin>
                <artifactId>maven-compiler-plugin</artifactId>
                <version>3.16.0</version>
            </plugin>
            <plugin>
                <artifactId>maven-surefire-plugin</artifactId>
                <version>{surefire}</version>
            </plugin>
        </plugins>
    </build>
</project>
""")
    run([*maven, "-DfailIfNoTests=true", "test"], cwd=project, check=True)
    report = ET.parse(project / "target/surefire-reports/TEST-consumer.StoreContractTest.xml")
    if len(report.findall("testcase")) < 10 or report.findall("testcase/skipped"):
        raise SystemExit("The consumer did not run the full store contract")
