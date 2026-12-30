---
name: meower-sip-setup
description: Set up the server side of the Meower SIP iPhone app on a FreePBX system - the company directory, ringing while the app is closed, Live Voicemail, Ask Reason for Calling and the voicemail list. Use when someone asks to install, check, change or remove any of these on their FreePBX or Asterisk server.
---

# Meower SIP server setup

[Meower SIP](https://github.com/star-glower/meower-sip) is an open-source iPhone phone app for
FreePBX. The app works with a stock server. These five optional features need a few files on it.

| Feature | What the person gets | Guide | Needs |
|---|---|---|---|
| Company directory | Typing `1` suggests `110 Anna` | [directory.md](references/directory.md) | — |
| Ringing when closed | An alert rings the iPhone; tapping it takes the call | [alerts.md](references/alerts.md) | — |
| Live Voicemail | Hear a message while it is being left, and pick up | [live-voicemail.md](references/live-voicemail.md) | the `meower-wake.conf` file |
| Ask Reason for Calling | Hear why someone is calling before talking to them | [screening.md](references/screening.md) | the `meower-wake.conf` file |
| Voicemail list | See, play and delete messages in the app | [voicemail-list.md](references/voicemail-list.md) | — |

Read the guide for a feature completely before changing anything for it. When installing several,
use the order of the table.

The files the guides install are in the repository's `companion/` folder:

```sh
git clone --depth 1 https://github.com/star-glower/meower-sip /root/meower-sip
```

The voicemail list is still a preview: add `--branch claude/next-preview` to get its file.

## Rules

- **Ask first** for anything you cannot find out: which extension(s), which inbound route (only
  for Ask Reason for Calling), and the server name the iPhone uses.
- **Back up before the first change** (`fwconsole backup` if the Backup module is set up,
  otherwise copy `/etc/asterisk` and dump the `asterisk` database). Say where the backup is.
- Change only the extensions and routes the person named.
- Never edit files that FreePBX generates. Custom dialplan is included from
  `/etc/asterisk/extensions_custom.conf`.
- Never expose the FreePBX web page to the internet. Ask before opening any firewall port.
- Do not print SIP secrets, database passwords or private keys. The person does need their own
  alert address and access keys; give those once, at the end.
- Prefer the FreePBX web page's settings. If you have no access to it, tell the person the exact
  clicks instead of editing the database, unless a guide gives a database fallback.
- Apply with `fwconsole reload`, then check the log for errors.
- Do not say something works until a real test call showed it. If you cannot place a call, ask
  the person to make the test and describe what should happen.

## Before you start

```sh
fwconsole -V                       # FreePBX 17 is what these guides were written for
asterisk -V
asterisk -rx "pjsip show endpoints" | head -40
for a in Originate ChanSpy Bridge Read Record SoftHangup VoiceMail; do
  asterisk -rx "core show application $a" | head -1
done
for f in CURL URIENCODE PJSIP_DIAL_CONTACTS STRREPLACE STAT DB_EXISTS CHANNELS; do
  asterisk -rx "core show function $f" | head -1
done
```

A "not registered" answer means a module is missing. Load or enable it before going on, and say so.

The guides were tested with plain Asterisk 20 and written from FreePBX 17's source code. They
have not yet run on every FreePBX installation: check each step, and report anything that differs.

## At the end, report

1. What to enter on the iPhone, if anything.
2. Every file, setting and database entry you added or changed.
3. What you tested and what you could not test.
4. How to undo it (each guide has a "Remove" section).
