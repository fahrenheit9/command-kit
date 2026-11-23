"""Check local HTML references and fragments without third-party dependencies."""

from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import unquote, urlsplit


class Document(HTMLParser):

    def __init__(self, path):
        super().__init__()
        self.ids = set()
        self.links = []
        self.feed(path.read_text())

    def handle_starttag(self, tag, attrs):
        values = dict(attrs)
        if "id" in values:
            self.ids.add(values["id"])
        for name in ("href", "src"):
            if name in values:
                self.links.append(values[name])


root = Path(__file__).resolve().parents[1] / "docs"
documents = {path: Document(path) for path in root.rglob("*.html")}
errors = []

for path, document in documents.items():
    for link in document.links:
        parsed = urlsplit(link)
        if parsed.scheme or parsed.netloc:
            continue
        target = (path.parent / unquote(parsed.path)).resolve() if parsed.path else path
        if not target.is_relative_to(root) or not target.is_file():
            errors.append(f"{path.name}: missing local target {link}")
        elif parsed.fragment and target in documents and unquote(parsed.fragment) not in documents[target].ids:
            errors.append(f"{path.name}: missing fragment {link}")

if errors:
    raise SystemExit("\n".join(errors))

print(f"Checked {len(documents)} HTML document(s): local references are valid")
