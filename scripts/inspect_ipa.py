#!/usr/bin/env python3
"""Prints what is inside an IPA and fails if the Core build contains something it should not."""
import plistlib
import sys
import zipfile

LANGUAGES = ("en", "de", "ru", "ro", "ro-MD")


def main(path):
    with zipfile.ZipFile(path) as ipa:
        names = ipa.namelist()
        # Signing apps unpack this on a phone, and stop at anything but plain files.
        broken = ipa.testzip()
        links = [i.filename for i in ipa.infolist() if (i.external_attr >> 16) & 0o170000 == 0o120000]
        apps = sorted({n.split("/")[1] for n in names if n.startswith("Payload/") and ".app/" in n})
        if len(apps) != 1:
            print(f"expected one app, found {apps}")
            return 1
        root = f"Payload/{apps[0]}/"
        info = plistlib.loads(ipa.read(root + "Info.plist"))

    for key in ("CFBundleIdentifier", "CFBundleShortVersionString", "CFBundleVersion",
                "MinimumOSVersion", "UIDeviceFamily", "UIBackgroundModes"):
        print(f"{key}: {info.get(key, '-')}")

    problems = [f"is a link: {name}" for name in links]
    if broken:
        problems.append(f"{broken} is damaged")
    if any(n.startswith(root + "PlugIns/") for n in names):
        problems.append("Core build must not contain app extensions")
    if root + "embedded.mobileprovision" in names:
        problems.append("unsigned build must not contain a provisioning profile")
    if root + "PrivacyInfo.xcprivacy" not in names:
        problems.append("privacy manifest is missing")
    for language in LANGUAGES:
        if not any(n.startswith(f"{root}{language}.lproj/") for n in names):
            problems.append(f"translation folder {language}.lproj is missing")

    for problem in problems:
        print(f"FAIL: {problem}")
    if not problems:
        print("inspection passed")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
