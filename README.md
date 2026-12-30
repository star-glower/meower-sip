# Meower SIP

An open-source iPhone phone app for **FreePBX**, with Apple's Liquid Glass design.

> **Early test version.** Expect rough edges.

## What it does

- Guided setup with a connection check that says what is wrong
- Calls over TLS with encrypted audio (UDP and TCP where your server needs them)
- The iPhone's own call screen, mute, speaker, hold, keypad tones
- Transfer right away, or ask your colleague first and then hand over
- Keypad that suggests extensions as you type
- See who is free, busy or ringing before you call
- Recents, favourites, contacts, voicemail count
- [Voicemail list](#voicemail-list): see who left a message, play it, delete it
- [Company directory](#company-directory) from your server
- [Rings when the app is closed](#ringing-when-the-app-is-closed), for free, without a paid Apple account
- [Live Voicemail](#live-voicemail): hear a message while it is left, and pick up
- [Ask Reason for Calling](#ask-reason-for-calling): press a button and hear why before you talk
- English, German, Russian and Romanian, light and dark
- A demo mode that needs no server

Out of the box, calls ring while Meower is open. The last three features above are set up
on your server, see [below](#set-up-your-phone-system).

## Get the IPA

1. Open the [latest release](https://github.com/star-glower/meower-sip/releases/latest).
2. Download **MeowerSIP-unsigned.ipa**.
3. The file is unsigned. Sign it before installing, for example with AltStore or
   Sideloadly on a Windows PC. Installing through TestFlight is planned.

Requires iOS 26 or newer.

## Set up the app

You need your server's address, an extension number and its **Secret** (FreePBX:
Applications → Extensions).

Meower uses TLS by default, which FreePBX does not switch on by itself. Either enable
it (Settings → Asterisk SIP Settings, with a certificate from Certificate Management),
or choose UDP in the app under **Advanced**. UDP is not encrypted, so keep it to your
own network or a VPN.

## Set up your phone system

These prompts are for an AI assistant that can work on your server, such as ChatGPT Codex or
Claude Code. Fill in the ⟨…⟩ parts and paste. Prefer to do it by hand? Each section links to
the steps.

### Everything at once

```text
You can run commands on my FreePBX server (over SSH). Set up all of Meower SIP's server features.

My extension is ⟨110⟩. The server's name for my iPhone is ⟨pbx.example.org⟩.
For Ask Reason for Calling I want the app's button, plus automatic asking on the inbound route
⟨number, name, or "none"⟩.

Get the instructions with:
git clone https://github.com/star-glower/meower-sip
Read skills/meower-sip-setup/SKILL.md, then all five guides in references/: directory, alerts, live-voicemail, screening and voicemail-list, in that order, and follow them exactly.

Back up before changing anything. Only change what I named above. Do not expose the
FreePBX web page to the internet, and ask me before opening any firewall port. Test what
you can, and at the end tell me what to do on my iPhone, everything you changed, what
is still untested, and how to undo it.
```

### Company directory

Typing `1` suggests `110 Anna`. Read-only: extension numbers and names, behind an access key.
[Steps by hand](skills/meower-sip-setup/references/directory.md)

```text
You can run commands on my FreePBX server (over SSH). Install Meower SIP's company directory.

The server's name for my iPhone is ⟨pbx.example.org⟩.

Get the instructions with:
git clone https://github.com/star-glower/meower-sip
Read skills/meower-sip-setup/SKILL.md, then references/directory.md, and follow them exactly.

Back up before changing anything. Only change what I named above. Do not expose the
FreePBX web page to the internet, and ask me before opening any firewall port. Test what
you can, and at the end tell me what to do on my iPhone, everything you changed, what
is still untested, and how to undo it.
```

### Ringing when the app is closed

Your server sends a loud alert through your own [Bark](https://github.com/Finb/Bark) server;
tap it and Meower takes the call. It is a notification, not the iPhone's call screen.
[Steps by hand](skills/meower-sip-setup/references/alerts.md)

```text
You can run commands on my FreePBX server (over SSH). Make my iPhone ring through Bark when Meower SIP is closed.

My extension is ⟨110⟩. The server's name for my iPhone is ⟨pbx.example.org⟩.

Get the instructions with:
git clone https://github.com/star-glower/meower-sip
Read skills/meower-sip-setup/SKILL.md, then references/alerts.md, and follow them exactly.

Back up before changing anything. Only change what I named above. Do not expose the
FreePBX web page to the internet, and ask me before opening any firewall port. Test what
you can, and at the end tell me what to do on my iPhone, everything you changed, what
is still untested, and how to undo it.
```

### Live Voicemail

While someone leaves a message your iPhone rings: listen without being heard, and pick up if it
matters. Sound only, no transcript.
[Steps by hand](skills/meower-sip-setup/references/live-voicemail.md)

```text
You can run commands on my FreePBX server (over SSH). Set up Meower SIP's Live Voicemail.

My extension is ⟨110⟩.

Get the instructions with:
git clone https://github.com/star-glower/meower-sip
Read skills/meower-sip-setup/SKILL.md, then references/live-voicemail.md, and follow them exactly.

Back up before changing anything. Only change what I named above. Do not expose the
FreePBX web page to the internet, and ask me before opening any firewall port. Test what
you can, and at the end tell me what to do on my iPhone, everything you changed, what
is still untested, and how to undo it.
```

### Ask Reason for Calling

While a call rings, press **Ask reason for calling**: the caller says why, your iPhone rings
again, you hear it, then accept, send to voicemail or decline. It can also ask every caller on
outside lines you choose. The button appears in the app once your server is set up.
[Steps by hand](skills/meower-sip-setup/references/screening.md)

```text
You can run commands on my FreePBX server (over SSH). Set up Meower SIP's Ask Reason for Calling.

My extension is ⟨110⟩. I want the app's button. Also ask every caller automatically on the
inbound route ⟨number, name, or "none"⟩.

Get the instructions with:
git clone https://github.com/star-glower/meower-sip
Read skills/meower-sip-setup/SKILL.md, then references/screening.md, and follow them exactly.

Back up before changing anything. Only change what I named above. Do not expose the
FreePBX web page to the internet, and ask me before opening any firewall port. Test what
you can, and at the end tell me what to do on my iPhone, everything you changed, what
is still untested, and how to undo it.
```

### Voicemail list

See who left a message, play it and delete it, right in the Voicemail tab. Each extension has its
own key.
[Steps by hand](skills/meower-sip-setup/references/voicemail-list.md)

```text
You can run commands on my FreePBX server (over SSH). Set up Meower SIP's voicemail list.

My extension is ⟨110⟩. The server's name for my iPhone is ⟨pbx.example.org⟩.

Get the instructions with:
git clone https://github.com/star-glower/meower-sip
Read skills/meower-sip-setup/SKILL.md, then references/voicemail-list.md, and follow them exactly.

Back up before changing anything. Only change what I named above. Do not expose the
FreePBX web page to the internet, and ask me before opening any firewall port. Test what
you can, and at the end tell me what to do on my iPhone, everything you changed, what
is still untested, and how to undo it.
```

### Use it as a skill

[`skills/meower-sip-setup`](skills/meower-sip-setup/SKILL.md) is a ready-made skill. Copy the
folder into your assistant's skills folder (for Claude Code, `~/.claude/skills/`), or upload it
where your assistant accepts skills. Then just ask, for example "set up Live Voicemail on my PBX".

## Build your own copy

Fork the repository; the workflows run in your fork. Change `MEOWER_BUNDLE_ID` in
`project.yml` to your own identifier before signing.

## Not for emergency calls

Do not rely on this app to reach emergency services.

## Licence and trademarks

The app is Apache-2.0, see [LICENSE](LICENSE). The server files in `companion/` are
AGPL-3.0. Included parts keep their own licences: libre, baresip, Opus and libg722
their permissive terms, OpenSSL Apache-2.0, and the certificate list
`App/Resources/cacert.pem` (Mozilla's roots, via certifi) MPL-2.0.

This is an independent project. It is not affiliated with or endorsed by Sangoma or
the FreePBX project.
