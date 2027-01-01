"""Check local HTML references and fragments without third-party dependencies."""

import json
import os
import re
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import unquote, urlsplit


class Document(HTMLParser):

    def __init__(self, path):
        super().__init__()
        self.cqrs_image = None
        self.ids = set()
        self.links = []
        self.text = []
        self.feed(path.read_text())

    def handle_data(self, data):
        self.text.append(data)

    def handle_starttag(self, tag, attrs):
        values = dict(attrs)
        if tag == "img" and "cqrs-diagram" in values.get("class", "").split():
            self.cqrs_image = values.get("src", "")
        if "id" in values:
            self.ids.add(values["id"])
        for name in ("href", "src"):
            if name in values:
                self.links.append(values[name])


repo = Path(__file__).resolve().parents[1]
root = repo / "docs/.vitepress/dist"
base = os.environ.get("DOCS_BASE", "/writ/")
release = os.environ.get("DOCS_RELEASE")
if not (root / "index.html").is_file():
    raise SystemExit("Missing site. Run npm --prefix docs run build first.")
documents = {path: Document(path) for path in root.rglob("*.html")}
errors = []

diagram = documents[root / "index.html"].cqrs_image
if not diagram or not diagram.startswith("data:image/svg+xml;base64,"):
    errors.append("Missing rendered CQRS diagram on the home page")

reference = root / "javadoc"
packages = reference / "ovh/fahrenheit/writ"
for symbol in (
    "core/CommandGateway", "spring/EnableWrit", "spring/web/CommandController",
    "spring/openapi/CommandOpenApiController", "starter/WritAutoConfiguration",
    "test/RecordingCommandBus", "store/testkit/ExecutionStoreContract",
):
    if packages / f"{symbol}.html" not in documents:
        errors.append(f"Missing API reference for {symbol}")

if reference / "index.html" not in documents:
    errors.append("Missing aggregate Javadoc index")

bookmarks = json.loads((repo / "docs/.vitepress/legacy.json").read_text())
for destination in bookmarks.values():
    page, _, fragment = destination.partition("#")
    documents[root / "index.html"].links.append(f"guide/{page}.html#{fragment}")

stable, snapshot = re.findall(r"<version>(.*?)</version>", (repo / "README.md").read_text())
preview = not release and stable.startswith("0.7.")
stable = release or (snapshot if preview else stable)
quickstart = documents[root / "guide/quickstart.html"]
installation = documents[root / "guide/installation.html"]
if "class LocalBusDemo" not in "".join(quickstart.text):
    errors.append("Quick start is missing the Spring Boot demo source")

suffixes = ("/writ/tree/main", "installation.html#snapshots") if preview else (
    f"/writ-core/{stable}", f"/writ-spring-boot-starter/{stable}", f"/writ/tree/v{stable}")
for suffix in suffixes:
    if not any(link.endswith(suffix) for link in quickstart.links):
        errors.append(f"Missing release link ending in {suffix}")

for document, version in ((quickstart, stable), (installation, release or snapshot), (documents[root / "index.html"], stable)):
    if f"<version>{version}</version>" not in "".join(document.text):
        errors.append(f"{document.path.name}: missing Maven version {version}")

if f"writ-spring-boot-starter:{stable}" not in "".join(installation.text):
    errors.append("Gradle dependency does not match the guide version")

if release:
    for path in [*root.glob("guide/*.html"), *root.glob("assets/**/*.js"), root / "index.html"]:
        if "maven-snapshots" in path.read_text() or f"{stable}-SNAPSHOT" in path.read_text():
            errors.append(f"{path.name}: development installation leaked into release")

if not list((root / "assets/chunks").glob("@localSearchIndex*.js")):
    errors.append("Missing local search index")

for path, document in documents.items():
    for link in document.links:
        parsed = urlsplit(link)
        if parsed.scheme or parsed.netloc:
            continue
        local = unquote(parsed.path)
        if local.startswith("/") and not local.startswith(base):
            errors.append(f"{path.name}: reference outside {base}: {link}")
            continue
        if local.startswith(base):
            target = root / local.removeprefix(base)
        else:
            target = path.parent / local if local else path
        if target.is_dir():
            target = target / "index.html"
        target = target.resolve()
        if not target.is_relative_to(root) or not target.is_file():
            errors.append(f"{path.name}: missing local target {link}")
        elif parsed.fragment and target in documents and unquote(parsed.fragment) not in documents[target].ids:
            errors.append(f"{path.name}: missing fragment {link}")

if errors:
    raise SystemExit("\n".join(errors))

print(f"Checked {len(documents)} HTML document(s): local references are valid")
