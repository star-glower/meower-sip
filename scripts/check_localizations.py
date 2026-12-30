#!/usr/bin/env python3
"""Fails if a translation is missing, or if code and catalog keys disagree."""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LANGUAGES = ("en", "de", "ru", "ro", "ro-MD")


def main():
    catalog = json.loads((ROOT / "App/Resources/Localizable.xcstrings").read_text(encoding="utf-8"))
    strings = catalog["strings"]
    problems = []

    # The permission prompts are in a second catalog, which code never refers to.
    info = json.loads((ROOT / "App/Resources/InfoPlist.xcstrings").read_text(encoding="utf-8"))
    for key, entry in [*strings.items(), *info["strings"].items()]:
        for language in LANGUAGES:
            unit = entry.get("localizations", {}).get(language, {}).get("stringUnit", {})
            if not unit.get("value", "").strip():
                problems.append(f"{key}: missing {language}")

    used = set()
    for source in (ROOT / "App").rglob("*.swift"):
        used.update(re.findall(r'\blang\("([^"\\]+)"\)', source.read_text(encoding="utf-8")))
    problems += [f"{key}: used in code but not in the catalog" for key in sorted(used - set(strings))]
    problems += [f"{key}: in the catalog but never used" for key in sorted(set(strings) - used)]

    if problems:
        print("\n".join(problems))
        return 1
    print(f"{len(strings)} keys complete in {', '.join(LANGUAGES)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
