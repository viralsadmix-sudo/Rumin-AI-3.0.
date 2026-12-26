#!/usr/bin/env python3
"""Dependency-free smoke checks for the Rumin website and web API."""
from html.parser import HTMLParser
import json
from pathlib import Path
import sys
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parents[1]
SITE = ROOT / "site"
BACKEND = ROOT / "backend" / "web-platform-node"
REQUIRED = {
    "index.html": ['id="messages"', 'id="chat-form"', 'id="chat-input"', 'id="voice-start"', "control-center.html", "google-login", "memory-save", "file-input", "new-chat", "chat-select"],
    "control-center.html": ["Google Login & User Accounts", "Owner / Developer Admin", "Google Drive Memory"],
    "privacy.html": ["Privacy Policy", "viralsadmix@gmail.com"],
    "security.html": ["Report a vulnerability"],
    "terms.html": ["Terms of Service"],
    "config.js": ["RUMIN_CONFIG", "googleClientId", "apiBaseUrl"],
}

class Checker(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.errors, self.ids, self.links = [], set(), []
    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if attrs.get("id"):
            if attrs["id"] in self.ids:
                self.errors.append("duplicate id: " + attrs["id"])
            self.ids.add(attrs["id"])
        key = "href" if tag in ("a", "link") else "src"
        if tag in ("a", "script", "link") and attrs.get(key):
            value = attrs[key]
            self.links.append((tag, value))
            if tag == "a" and attrs.get("target") == "_blank":
                rel = set((attrs.get("rel") or "").lower().split())
                if not {"noopener", "noreferrer"}.issubset(rel):
                    self.errors.append("new-tab link missing noopener/noreferrer: " + value)

def main():
    failures = []
    html_files = sorted(SITE.glob("*.html"))
    for name, snippets in REQUIRED.items():
        path = SITE / name
        if not path.exists():
            failures.append("missing required file: " + name)
            continue
        content = path.read_text(encoding="utf-8")
        for snippet in snippets:
            if snippet not in content:
                failures.append(name + ": missing " + repr(snippet))
    for path in html_files:
        parser = Checker()
        try:
            parser.feed(path.read_text(encoding="utf-8"))
            parser.close()
        except Exception as exc:
            failures.append(path.name + ": HTML parse error: " + str(exc))
        failures.extend(path.name + ": " + e for e in parser.errors)
        for tag, target in parser.links:
            parsed = urlparse(target)
            if parsed.scheme or target.startswith(("#", "mailto:", "tel:")):
                continue
            local = (path.parent / parsed.path).resolve()
            if parsed.path and not local.exists():
                failures.append(path.name + ": broken local " + tag + " reference: " + target)
    js = SITE / "assistant.js"
    if not js.exists():
        failures.append("missing site/assistant.js")
    else:
        source = js.read_text(encoding="utf-8")
        for forbidden in ("innerHTML =", "eval(", "new Function("):
            if forbidden in source:
                failures.append("assistant.js contains unsafe pattern: " + forbidden)
        for required in ("noopener noreferrer", "recovery code", "speechSynthesis", "encryptMemory", "decryptMemory", "sessionToken"):
            if required not in source:
                failures.append("assistant.js missing expected feature: " + required)
    for name in ("server.js", "package.json", "README.md"):
        if not (BACKEND / name).exists():
            failures.append("missing web API backend file: " + name)
    if (BACKEND / "server.js").exists():
        server = (BACKEND / "server.js").read_text(encoding="utf-8")
        for marker in (
            "allowedOrigins.includes(origin)",
            "db.runTransaction(async tx=>",
            "validWebEnvelope(envelope)",
            "ownerConfigured:OWNER_EMAILS.length>0",
        ):
            if marker not in server:
                failures.append("server.js missing hardening marker: " + marker)
        if 'allowedOrigins.includes("*")' in server:
            failures.append("server.js must not allow wildcard CORS origins")
    if js.exists():
        for marker in ("saved?.expiresAt", "Date.parse(saved.expiresAt)>Date.now()"):
            if marker not in source:
                failures.append("assistant.js missing session-expiry check: " + marker)
    try:
        package = json.loads((BACKEND / "package.json").read_text(encoding="utf-8"))
        if package.get("name") != "rumin-web-platform-api" or "start" not in package.get("scripts", {}):
            failures.append("web API package.json is missing expected package metadata")
    except Exception as exc:
        failures.append("web API package.json is invalid: " + str(exc))
    if failures:
        print("Website checks FAILED:")
        for item in failures:
            print(" - " + item)
        return 1
    print("Website checks passed: " + str(len(html_files)) + " HTML pages, local references, account/memory UI, backend and safety markers.")
    return 0

if __name__ == "__main__":
    sys.exit(main())
