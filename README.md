# Meower SIP

An open-source iPhone phone app for **FreePBX**, with Apple's Liquid Glass design.

> **Early test version.** Expect rough edges.

## What it does

- Guided setup with a connection check that says what is wrong
- Calls over TLS with encrypted audio (UDP and TCP where your server needs them)
- The iPhone's own call screen, mute, speaker, hold, keypad tones, transfer
- Keypad that suggests extensions as you type
- Recents, favourites, contacts, voicemail count
- Company directory from your server ([two-minute setup](companion/README.md))
- English, German, Russian and Romanian, light and dark
- A demo mode that needs no server

**Calls only ring while Meower is open.** Ringing when the app is closed needs a push
service and is planned, along with screening and Live Voicemail. See [PLAN.md](PLAN.md).

## Get the IPA

1. Open the **Actions** tab and pick the newest **Build IPA** run.
2. Download **MeowerSIP-unsigned-ipa**.
3. The file is unsigned. Sign it before installing, for example with AltStore or
   Sideloadly on a Windows PC. Installing through TestFlight is planned.

Requires iOS 26 or newer.

## Set up

You need your server's address, an extension number and its **Secret** (FreePBX:
Applications → Extensions).

Meower uses TLS by default, which FreePBX does not switch on by itself. Either enable
it (Settings → Asterisk SIP Settings, with a certificate from Certificate Management),
or choose UDP in the app under **Advanced**. UDP is not encrypted, so keep it to your
own network or a VPN.

## Build your own copy

Fork the repository; the workflows run in your fork. Change `MEOWER_BUNDLE_ID` in
`project.yml` to your own identifier before signing.

## Not for emergency calls

Do not rely on this app to reach emergency services.

## Licence and trademarks

The app is Apache-2.0, see [LICENSE](LICENSE). The server script in `companion/` is
AGPL-3.0. Included parts keep their own licences: libre, baresip, Opus and libg722
their permissive terms, OpenSSL Apache-2.0, and the certificate list
`App/Resources/cacert.pem` (Mozilla's roots, via certifi) MPL-2.0.

This is an independent project. It is not affiliated with or endorsed by Sangoma or
the FreePBX project.
