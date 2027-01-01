"""Pin the first published Writ release after reviewing its Central artifacts."""

import hashlib
import json
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
import xml.etree.ElementTree as ET
from zipfile import ZipFile

BASE = Path(__file__).resolve().parent
VERSION = "0.8.0"
CENTRAL = "https://repo.maven.apache.org/maven2/ovh/fahrenheit/writ"


def main():
    pom = ET.parse(BASE.parent / "pom.xml")
    modules = [m.text for m in pom.findall("{*}modules/{*}module") if m.text.startswith("writ-")]
    if len(set(modules)) != 7:
        raise SystemExit("Expected seven Writ libraries")

    hashes = {}
    with TemporaryDirectory() as work:
        for module in modules:
            jar = Path(work) / f"{module}-{VERSION}.jar"
            url = f"{CENTRAL}/{module}/{VERSION}/{jar.name}"
            subprocess.run(["curl", "-fsSL", "--max-time", "45", url, "-o", jar], check=True)
            with ZipFile(jar) as archive:
                if not any(n.startswith("ovh/fahrenheit/writ/") and n.endswith(".class") for n in archive.namelist()):
                    raise SystemExit(f"Missing Writ classes in {jar.name}")
            hashes[module] = hashlib.sha256(jar.read_bytes()).hexdigest()

    print(json.dumps({"version": VERSION, "modules": hashes, "new": []}, indent=2))


if __name__ == "__main__":
    main()
