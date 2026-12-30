# Meower SIP

Open-source iPhone SIP softphone (SwiftUI, Liquid Glass) built for FreePBX. Full plan: `PLAN.md`.

## Rules

- The owner has no Mac. Everything must build in GitHub Actions; never require local Xcode steps.
- The repository is public: never commit server addresses, passwords, certificates or signing keys.
- UI languages: English, German, Russian, Romanian (plus a Romanian (Moldova) entry).
  Add every string to `App/Resources/Localizable.xcstrings` and use it as `lang("some.key")`.
- SIP engine: baresip + libre (BSD). Do not add GPL or AGPL code to the app. Companion server parts are AGPL-3.0.
- The Xcode project is generated from `project.yml`; do not commit `.xcodeproj` or `App/Info.plist`.
- Push only when the owner asks.

## Checks

```sh
python3 scripts/check_localizations.py
companion/test.sh && companion/test-voicemail.sh   # server scripts (needs php, curl)
engine/build.sh host        # builds the SIP engine for this machine and runs its smoke test
engine/test/run.sh          # test calls against a throwaway Asterisk (needs asterisk, openssl, php, curl)
swift test --package-path Packages/MeowerCore   # or in the swift:6.1-noble container
```

SwiftUI cannot be compiled on Linux. `swiftc -frontend -parse` checks syntax; the real build is the GitHub Actions run.
