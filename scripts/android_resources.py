#!/usr/bin/env python3
"""Turns the iOS app's texts, licences and certificates into Android resources.

    android_resources.py <App/Resources> <strings.json> <resource folder> <asset folder>

strings.json holds the texts only Android has, and those it words differently.
"tab.calls" becomes R.string.tab_calls. Called by android/app/build.gradle.kts.
"""
import json
import re
import shutil
import sys
from pathlib import Path
from xml.sax.saxutils import escape

FOLDERS = {"en": "values", "de": "values-de", "ru": "values-ru", "ro": "values-ro", "ro-MD": "values-b+ro+MD"}


def android_text(text):
    count = 0

    def number(_):
        nonlocal count
        count += 1
        return f"%{count}$s"

    text = re.sub("%@", number, text)
    text = escape(text.replace("\\", "\\\\"))
    text = text.replace("'", "\\'").replace('"', '\\"').replace("\n", "\\n")
    return "\\" + text if text[:1] in "@?" else text


def main():
    shared, overrides, resources, assets = map(Path, sys.argv[1:5])
    texts = {}
    for key, entry in json.loads((shared / "Localizable.xcstrings").read_text())["strings"].items():
        texts[key] = {lang: item["stringUnit"]["value"] for lang, item in entry["localizations"].items()}
    texts.update(json.loads(overrides.read_text()))

    for folder in (resources, assets):
        shutil.rmtree(folder, ignore_errors=True)
    for lang, folder in FOLDERS.items():
        lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
        for key, values in sorted(texts.items()):
            # Moldovan is Romanian unless it is worded differently.
            value = values.get(lang) or (values.get("ro") if lang == "ro-MD" else None)
            if not value:
                sys.exit(f"{key} has no text for {lang}")
            lines.append(f'    <string name="{key.replace(".", "_")}">{android_text(value)}</string>')
        lines.append("</resources>")
        (resources / folder).mkdir(parents=True)
        (resources / folder / "strings.xml").write_text("\n".join(lines) + "\n")

    assets.mkdir(parents=True)
    shutil.copy(shared / "cacert.pem", assets)
    for licence in (shared / "Licenses").glob("*.txt"):
        shutil.copy(licence, assets)


if __name__ == "__main__":
    main()
