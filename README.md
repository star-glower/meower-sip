# Meower SIP

An open-source iPhone phone app for **FreePBX**, with Apple's Liquid Glass design.

> **Early work in progress.** The app cannot make calls yet.

## What works today

- Five-tab shell and a glass keypad
- English, German, Russian and Romanian, switchable inside the app
- Light and dark appearance
- A GitHub Actions workflow that builds an unsigned IPA
- A build script for the SIP engine (libre, baresip, OpenSSL, Opus, libg722)

Calling, the company directory with suggestions, push notifications, screening and
Live Voicemail are planned. See [PLAN.md](PLAN.md).

## Get the IPA

1. Open the **Actions** tab and pick the newest **Build IPA** run.
2. Download **MeowerSIP-unsigned-ipa**.
3. The file is unsigned. Sign it before installing, for example with AltStore or
   Sideloadly on a Windows PC. Installing through TestFlight is planned.

Requires iOS 26 or newer.

## Build your own copy

Fork the repository; the workflows run in your fork. Change `MEOWER_BUNDLE_ID` in
`project.yml` to your own identifier before signing.

## Not for emergency calls

Do not rely on this app to reach emergency services.

## Licence and trademarks

Apache-2.0, see [LICENSE](LICENSE). The SIP engine's parts keep their own licences:
libre, baresip, Opus and libg722 their respective permissive terms, OpenSSL Apache-2.0.

This is an independent project. It is not affiliated with or endorsed by Sangoma or
the FreePBX project.
