#!/usr/bin/env python3
"""Dependency-free smoke checks for the static Rumin website."""
from html.parser import HTMLParser
from pathlib import Path
import sys
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parents[1] / "site"
REQUIRED = {
    "index.html": ["id=\"messages\"", "id=\"chat-form\"", "id=\"chat-input\"", "id=\"voice-start\"", "control-center.html"],
    "control-center.html": ["Google Login & User Accounts", "Owner / Developer Admin", "Google Drive Memory"],
    "privacy.html": ["Privacy Policy", "viralsadmix@gmail.com"],
    "security.html": ["Report a vulnerability"],
    "terms.html": ["Terms of Service"],
}

class Checker(HTMLParser):
    def __init__(self, file):
        super().__init__(convert_charrefs=True)
        self.file = file
        self.errors = []
        self.ids = set()
        self.links = []
        self.external_targets = []
    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if attrs.get("id"):
            if attrs["id"] in self.ids:
                self.errors.append(f"duplicate id: {attrs['id']}")
            self.ids.add(attrs["id"])
        if tag in ("a", "script", "link"):
            key = "href" if tag in ("a", "link") else "src"
            value = attrs.get(key)
            if value:
                self.links.append((tag, value))
            if tag == "a" and attrs.get("target") == "_blank":
                rel = set((attrs.get("rel") or "").lower().split())
                if not {"noopener", "noreferrer"}.issubset(rel):
                    self.errors.append(f"external new-tab link missing noopener/noreferrer: {value}")

def main():
    failures = []
    html_files = sorted(ROOT.glob("*.html"))
    if not html_files:
        failures.append("no site HTML files found")
    for name, snippets in REQUIRED.items():
        path = ROOT / name
        if not path.exists():
            failures.append(f"missing required page: {name}")
            continue
        content = path.read_text(encoding="utf-8")
        for snippet in snippets:
            if snippet not in content:
                failures.append(f"{name}: missing required content {snippet!r}")
    for path in html_files:
        parser = Checker(path)
        try:
            parser.feed(path.read_text(encoding="utf-8"))
            parser.close()
        except Exception as exc:
            failures.append(f"{path.name}: HTML parse error: {exc}")
        failures.extend(f"{path.name}: {error}" for error in parser.errors)
        for tag, target in parser.links:
            parsed = urlparse(target)
            if parsed.scheme or target.startswith(("#", "mailto:", "tel:")):
                continue
            local = (path.parent / parsed.path).resolve()
            if parsed.path and not local.exists():
                failures.append(f"{path.name}: broken local {tag} reference: {target}")
    assistant = ROOT / "assistant.js"
    if not assistant.exists():
        failures.append("missing site/assistant.js")
    else:
        js = assistant.read_text(encoding="utf-8")
        for forbidden in ("innerHTML =", "eval(", "new Function("):
            if forbidden in js:
                failures.append(f"assistant.js: unsafe DOM/eval pattern found: {forbidden}")
        for required in ("noopener", "noopener noreferrer", "recovery code", "speechSynthesis"):
            if required not in js:
                failures.append(f"assistant.js: expected safety/voice marker missing: {required}")
    if failures:
        print("Website checks FAILED:")
        for failure in failures:
            print(" -", failure)
        return 1
    print(f"Website checks passed: {len(html_files)} HTML pages, local references, required UI and safety checks.")
    return 0

if __name__ == "__main__":
    sys.exit(main())
