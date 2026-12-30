#!/usr/bin/env python3
"""Turns the iOS app's texts, licences and certificates into Android resources.

    android_resources.py <App/Resources> <strings.json> <resource folder> <asset folder>

strings.json holds the texts the iPhone app does not have, and those worded differently elsewhere.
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


def load_texts(shared, *overrides):
    texts = {}
    for key, entry in json.loads((shared / "Localizable.xcstrings").read_text())["strings"].items():
        texts[key] = {lang: item["stringUnit"]["value"] for lang, item in entry["localizations"].items()}
    for file in overrides:
        texts.update(json.loads(file.read_text()))
    return texts


def text_for(texts, key, lang):
    # Moldovan is Romanian unless it is worded differently.
    value = texts[key].get(lang) or (texts[key].get("ro") if lang == "ro-MD" else None)
    if not value:
        sys.exit(f"{key} has no text for {lang}")
    return value


def main():
    shared, overrides, resources, assets = map(Path, sys.argv[1:5])
    texts = load_texts(shared, overrides)

    for folder in (resources, assets):
        shutil.rmtree(folder, ignore_errors=True)
    for lang, folder in FOLDERS.items():
        lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
        for key in sorted(texts):
            lines.append(f'    <string name="{key.replace(".", "_")}">{android_text(text_for(texts, key, lang))}</string>')
        lines.append("</resources>")
        (resources / folder).mkdir(parents=True)
        (resources / folder / "strings.xml").write_text("\n".join(lines) + "\n")

    assets.mkdir(parents=True)
    shutil.copy(shared / "cacert.pem", assets)
    for licence in (shared / "Licenses").glob("*.txt"):
        shutil.copy(licence, assets)


if __name__ == "__main__":
    main()
