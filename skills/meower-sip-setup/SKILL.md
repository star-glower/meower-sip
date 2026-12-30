---
name: meower-sip-setup
description: Set up a FreePBX phone system for the Meower SIP phone app (iPhone, iPad, Android), on a new empty machine or on a server already in use - the Meower SIP page that manages everything, the company directory, voicemail list, Live Voicemail, Ask Reason for Calling, and ringing while the iPhone app is closed. Use when someone asks to set up FreePBX for Meower, or to install, check, change, repair or remove any of these on their FreePBX or Asterisk server.
---

# Meower SIP server setup

[Meower SIP](https://github.com/star-glower/meower-sip) is an open-source phone app for FreePBX.
The app works with a stock server. Its optional features are managed on the **Meower SIP page**, a
FreePBX module: every feature is a switch, and a QR code sets up a phone.

**On FreePBX 17 always use the page.** Start with [freepbx-page.md](references/freepbx-page.md). It
installs the files, writes the settings and takes over anything that was set up by hand before.

| Feature | What the person gets | On the page | Guide |
|---|---|---|---|
| Company directory | Typing `1` suggests `110 Anna` | For everyone | [directory.md](references/directory.md) |
| Ask Reason for Calling | A button on ringing calls: hear why before talking | For everyone; Outside lines | [screening.md](references/screening.md) |
| Voicemail list | See, play and delete messages in the app | per extension | [voicemail-list.md](references/voicemail-list.md) |
| Live Voicemail | Hear a message while it is being left, and pick up | per extension | [live-voicemail.md](references/live-voicemail.md) |
| Rings when closed | iPhone only: an alert rings, tapping it takes the call | per extension, after Bark is set up | [alerts.md](references/alerts.md) |

Android phones ring by themselves while the app is closed; they need nothing on the server.

The "By hand" part of each guide is for FreePBX 16 or a server where the page cannot be installed.
**Never mix the two:** once the page is installed, do not edit `/etc/asterisk/meower/`, the
`meower-…` files or their lines in `extensions_custom.conf` yourself. The page writes them again.

## Where to start

| The person has | Guide |
|---|---|
| An empty machine, no phone system yet | [new-server.md](references/new-server.md): FreePBX itself, extensions, encryption, the page |
| A phone system that people use | [existing-server.md](references/existing-server.md): look first, agree, back up, change, compare |
| The page installed, one question or fault | The feature's guide above, or [freepbx-page.md](references/freepbx-page.md) |

Not sure whether it is empty? Then it is not: use the second one.

Two helpers in `companion/freepbx/` save you from the database. `survey.sh` only looks: run it
before and after, and compare. `setup.php` presses the page's switches from the command line, adds
extensions and switches TLS on, and leaves alone what exists.

## Get the files

```sh
git clone --depth 1 https://github.com/star-glower/meower-sip /root/meower-sip
```

## Rules

- **Ask first** for anything you cannot find out: which extension(s), and the server name phones use.
- **Back up before the first change** (`fwconsole backup` if the Backup module is set up,
  otherwise copy `/etc/asterisk` and dump the `asterisk` database). Say where the backup is.
- Change only what the person asked for. Use `setup.php` or let them press the switch on the page;
  never write to the database.
- Never edit files that FreePBX generates.
- Never expose the FreePBX web page to the internet. Ask before opening any firewall port.
- Do not print SIP secrets, database passwords or private keys. A setup code contains the
  extension's secret: do not read it out of the page or paste it anywhere.
- After a change apply it with `fwconsole reload`, then check the log for errors.
- Do not say something works until the page's Check or a real test call showed it. If you cannot
  place a call, ask the person to make the test and describe what should happen.

## Before you start

```sh
fwconsole -V        # 17 for the page
asterisk -V
asterisk -rx "pjsip show endpoints" | head -40
asterisk -rx "pjsip show transports"
fwconsole ma list | grep -i meower          # is the page there already?
grep -n meower /etc/asterisk/extensions_custom.conf   # set up by hand before?
```

The features were tested on FreePBX 17 with Asterisk 20, on a test system. Report anything that
behaves differently.

## At the end, report

1. What to press on the page and what to do on the phone.
2. Everything you added or changed.
3. What you tested and what you could not test.
4. How to undo it.
