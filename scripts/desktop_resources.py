#!/usr/bin/env python3
"""Turns the iOS app's texts, licences and certificates into what the desktop app reads.

    desktop_resources.py <App/Resources> <shared strings.json> <desktop strings.json> <source folder> <resource folder>

"tab.calls" becomes R.string.tab_calls, its place in texts/<language>.json. Called by desktop/build.gradle.kts.
"""
import json
import re
import shutil
import sys
from pathlib import Path

from android_resources import FOLDERS, load_texts, text_for


def java_text(text):
    count = 0

    def number(_):
        nonlocal count
        count += 1
        return f"%{count}$s"

    return re.sub("%@", number, text)


def main():
    shared, common, desktop, source, resources = map(Path, sys.argv[1:6])
    texts = load_texts(shared, common, desktop)
    keys = sorted(texts)

    for folder in (source, resources):
        shutil.rmtree(folder, ignore_errors=True)
        folder.mkdir(parents=True)
    names = "\n".join(f"        const val {key.replace('.', '_')} = {index}" for index, key in enumerate(keys))
    (source / "R.kt").write_text(f"package io.github.starglower.meowersip\n\nobject R {{\n    object string {{\n{names}\n    }}\n}}\n")

    (resources / "texts").mkdir()
    for lang in FOLDERS:
        values = [java_text(text_for(texts, key, lang)) for key in keys]
        (resources / "texts" / f"{lang}.json").write_text(json.dumps(values, ensure_ascii=False), encoding="utf-8")
    for licence in (shared / "Licenses").glob("*.txt"):
        shutil.copy(licence, resources)


if __name__ == "__main__":
    main()
