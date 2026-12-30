# Meower SIP

Open-source SIP softphone for FreePBX: iPhone and iPad (`App/`, SwiftUI, Liquid Glass), Android 14+ phones
and tablets (`android/`, Compose, imitation glass), Windows, macOS and Linux (`desktop/`, Compose Multiplatform),
and a FreePBX page (`companion/freepbx/`). Full plan: `PLAN.md`.

## Rules

- The owner has no Mac. Everything must build in GitHub Actions; never require local Xcode steps.
- The repository is public: never commit server addresses, passwords, certificates or signing keys.
- UI languages: English, German, Russian, Romanian (plus a Romanian (Moldova) entry).
  Add every string to `App/Resources/Localizable.xcstrings` and use it as `lang("some.key")`.
  Android and desktop read the same file (`some.key` becomes `R.string.some_key`); texts that iOS does not have, or
  that must differ, go into `shared/strings.json` (both) or `desktop/strings.json` (desktop only).
- `shared/` is Kotlin compiled into both the Android and the desktop app. What differs has the same name in both,
  mostly in `ui/Platform.kt`. No Android imports in `shared/`.
- SIP engine: baresip + libre (BSD). Do not add GPL or AGPL code to the app. Companion server parts are AGPL-3.0.
- The Xcode project is generated from `project.yml`; do not commit `.xcodeproj` or `App/Info.plist`.
- Do not commit `android/local.properties`, keystores or APKs.
- Push only when the owner asks.

## Checks

```sh
python3 scripts/check_localizations.py
companion/test.sh && companion/test-voicemail.sh   # server scripts (needs php, curl)
engine/build.sh host        # builds the SIP engine for this machine and runs its smoke test
engine/test/run.sh          # test calls against a throwaway Asterisk (needs asterisk, openssl, php, curl)
swift test --package-path Packages/MeowerCore   # or in the swift:6.1-noble container
engine/build.sh android     # the engine for Android (needs ANDROID_NDK_HOME); before assembleRelease
engine/build.sh desktop     # the engine for this Linux or Mac (needs a JDK; Linux: libpulse-dev)
engine/build.sh windows     # the engine for Windows, on Linux with mingw-w64
android/gradlew -p desktop test createDistributable   # the desktop app; then desktop/smoke.sh <folder> takes pictures
android/gradlew -p android testDebugUnitTest lintRelease assembleRelease   # needs the Android SDK
companion/freepbx/build.sh build/module         # packs the FreePBX page
companion/freepbx/test.php, test-calls.sh       # need a throwaway FreePBX 17; see their first lines
```

SwiftUI cannot be compiled on Linux. `swiftc -frontend -parse` checks syntax; the real build is the GitHub Actions run.

After a push, CI also tries the Android app on emulators (`android/device-test/run.py`: demo screenshots and real
calls) and photographs the iOS demo and
the desktop app on Windows, macOS and Linux. The pictures land on the `screenshots` branch.
