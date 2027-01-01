"""Package verified VitePress builds and assemble Pages from GitHub Release assets."""

import argparse
import json
import os
import re
import subprocess
import sys
from pathlib import Path
from xml.etree import ElementTree
from zipfile import ZipFile, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parents[1]
DOCS = ROOT / "docs"
DIST = DOCS / ".vitepress/dist"
ASSET = "writ-docs.zip"


def version_key(version):
    if not re.fullmatch(r"(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)", version):
        raise ValueError(f"Invalid documentation version {version}")
    return tuple(map(int, version.split(".")))


def build(output, version):
    """Build both bases from one checkout without rewriting generated asset paths."""
    development = version.endswith("-SNAPSHOT")
    version_key(version.removesuffix("-SNAPSHOT"))
    folder = "dev" if development else version
    with ZipFile(output, "x", ZIP_DEFLATED) as archive:
        archive.writestr("version.txt", version)
        for prefix, base in (("root", "/writ/"), ("edition", f"/writ/{folder}/")):
            env = dict(os.environ, DOCS_BASE=base, DOCS_RELEASE="" if development else version)
            subprocess.run(["node_modules/.bin/vitepress", "build"], cwd=DOCS, env=env, check=True)
            subprocess.run([sys.executable, "scripts/check-docs.py"], cwd=ROOT, env=env, check=True)
            for path in DIST.rglob("*"):
                if not path.is_file():
                    continue
                relative = path.relative_to(DIST).as_posix()
                name = prefix + "/" + relative
                if not development and relative.startswith("javadoc/") and path.suffix == ".html":
                    repository = "https://github.com/fahrenheit9/writ/blob/"
                    archive.writestr(name, path.read_text().replace(repository + "main/", repository + f"v{version}/"))
                else:
                    archive.write(path, name)


def asset_name(version):
    return "command-kit-docs.zip" if version_key(version) < (0, 8, 0) else ASSET


def legacy_page(data, base):
    """Rebase only deployed copies. Leave the published ZIP and historical coordinates intact."""
    old = "/command-kit/"
    new = "/writ/"
    text = data.decode()
    # VitePress compiled the version picker's base lengths into the old JS.
    text = text.replace(f'location.pathname.slice({len(base)})', f'location.pathname.slice({len(base) - len(old) + len(new)})')
    text = text.replace(f'"{base}".slice({len(old)})', f'"{base}".slice({len(new)})')
    text = text.replace("fahrenheit9.github.io" + old, "fahrenheit9.github.io" + new)
    return re.sub(r"(?<![\w./-])/command-kit/", new, text).encode()


def fetch_releases(directory):
    tags = subprocess.check_output([
        "gh", "api", "--paginate", "repos/{owner}/{repo}/releases",
        "--jq", ".[] | select(.draft == false and .prerelease == false) | .tag_name",
    ], text=True).splitlines()
    for tag in tags:
        if not re.fullmatch(r"v\d+\.\d+\.\d+", tag):
            continue
        version = tag[1:]
        if version_key(version) >= (0, 6, 0):
            subprocess.run(["gh", "release", "download", tag, "--pattern", asset_name(version),
                            "--output", directory / f"{version}.zip"], check=True)


def extract(archive, prefix, destination):
    destination.mkdir(parents=True)
    version = archive.read("version.txt").decode()
    legacy = not version.endswith("-SNAPSHOT") and asset_name(version) != ASSET
    base = "/command-kit/" + (version + "/" if prefix == "edition" else "")
    for entry in archive.namelist():
        if not entry.startswith(prefix + "/"):
            continue
        relative = Path(entry.removeprefix(prefix + "/"))
        if relative.is_absolute() or ".." in relative.parts:
            raise ValueError(f"Invalid archive path {entry}")
        path = destination / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open("xb") as file:
            data = archive.read(entry)
            if legacy and path.suffix in {".js", ".css", ".html", ".json"}:
                data = legacy_page(data, base)
            file.write(data)

    for required in ("index.html", "guide/quickstart.html", "javadoc/index.html", "hashmap.json", "mark.svg"):
        if not (destination / required).is_file():
            raise ValueError(f"Missing {required} in {archive.filename}")
    return ["index.html", *sorted("guide/" + path.name for path in (destination / "guide").glob("*.html"))]


def assemble(directory, site):
    """Always assemble into a fresh directory. Reject missing or mismatched bundles."""
    if not (directory / "dev.zip").is_file():
        raise ValueError("Missing development guide")
    releases = sorted((p.stem for p in directory.glob("*.zip") if p.stem != "dev"),
                      key=version_key, reverse=True)
    latest = releases[0] if releases else None
    pages = {}
    for folder in [*releases, "dev"]:
        with ZipFile(directory / f"{folder}.zip") as archive:
            version = archive.read("version.txt").decode()
            if folder == "dev":
                if not version.endswith("-SNAPSHOT"):
                    raise ValueError("Expected development documentation")
                version_key(version.removesuffix("-SNAPSHOT"))
                development = version
            elif version != folder:
                raise ValueError(f"Documentation version mismatch for {folder}")
            if folder == (latest or "dev"):
                pages[""] = extract(archive, "root", site)
            pages[folder + "/"] = extract(archive, "edition", site / folder)

    manifest = dict(stable=latest, development=development, releases=releases, pages=pages)
    (site / "versions.json").write_text(json.dumps(manifest, indent=2))
    return manifest


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("operation", choices=["build", "assemble"])
    parser.add_argument("--bundles", type=Path, default=ROOT / "target/bundles")
    parser.add_argument("--site", type=Path, default=ROOT / "target/site-pages")
    parser.add_argument("--fetch", action="store_true")
    args = parser.parse_args()
    args.bundles.mkdir(parents=True, exist_ok=True)
    if args.operation == "build":
        version = ElementTree.parse(ROOT / "pom.xml").findtext("{*}version")
        stable, snapshot = re.findall(r"<version>(.*?)</version>", (ROOT / "README.md").read_text())
        if version != (snapshot if version.endswith("-SNAPSHOT") else stable):
            sys.exit("Guide version does not match the Maven reactor")
        subprocess.run([sys.executable, "scripts/build-javadoc.py"], cwd=ROOT, check=True)
        output = args.bundles / ("dev.zip" if version.endswith("-SNAPSHOT") else ASSET)
        output.unlink(missing_ok=True)
        build(output, version)
    else:
        if args.fetch:
            fetch_releases(args.bundles)
        assemble(args.bundles, args.site)
