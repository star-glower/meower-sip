# Meower SIP

An open-source phone app for **FreePBX**, on iPhone, iPad, Android phones and tablets,
and on computers with Windows, macOS or Linux.

<p>
  <a href="docs/video/meower-sip.mp4"><img src="docs/images/video.jpg" width="94%" alt="Watch the video: Meower SIP in two and a half minutes"></a>
</p>

[Watch the video](docs/video/meower-sip.mp4) (2:31, with music)

<p>
  <img src="docs/images/iphone-calls.png" width="23%" alt="Calls on an iPhone">
  <img src="docs/images/android-keypad.png" width="23%" alt="The keypad on an Android phone">
  <img src="docs/images/android-call.png" width="23%" alt="A call on an Android phone">
  <img src="docs/images/iphone-incoming.png" width="23%" alt="An incoming call on an iPhone">
</p>
<p>
  <img src="docs/images/desktop-calls.png" width="94%" alt="Calls and the keypad on a computer">
</p>

## What it does

- Scan a code from your FreePBX page and the phone is set up
- Calls over TLS with encrypted audio (UDP and TCP where your server needs them)
- Mute, speaker, hold, keypad tones; transfer right away or ask your colleague first
- Keypad that suggests extensions as you type
- See who is free, busy or ringing before you call
- Recents, favourites, contacts
- [Voicemail list](#voicemail-list): see who left a message, play it, delete it
- [Company directory](#company-directory) from your server
- [Rings when the app is closed](#ringing-when-the-app-is-closed)
- [Live Voicemail](#live-voicemail): hear a message while it is left, and pick up
- [Ask Reason for Calling](#ask-reason-for-calling): press a button and hear why before you talk
- Tablets and computers show the keypad next to your calls
- On a computer: just type a number and press Enter, pick your headset, and click `tel:` links
- English, German, Russian and Romanian, light and dark
- A demo mode that needs no server

| | iPhone and iPad | Android | Computer |
|---|---|---|---|
| Needs | iOS 26 | Android 14 | Windows 10, macOS 12 (Apple chip), or Ubuntu 22.04 / Debian 12 |
| Look | Apple's Liquid Glass | Its own glass, bent and blurred live | The same as Android |
| Incoming call | The iPhone's own screen | The app's screen, also when locked | A small window in the corner |
| Rings when closed | Through [Bark](#ringing-when-the-app-is-closed) | By itself | While it runs next to the clock |

## Get the app

Everything is in the [latest release](https://github.com/star-glower/meower-sip/releases/latest).

**iPhone and iPad:** download **MeowerSIP-unsigned.ipa** and sign it, for example with AltStore
or Sideloadly on a Windows PC.

**Android:** download **MeowerSIP.apk** on the phone and open it. Android asks once whether your
browser may install apps. Then allow what the app asks for on its first page: without it, calls
cannot ring.

**Windows:** download and open **MeowerSIP-windows.exe**. Windows warns about an unknown publisher,
because a certificate for that costs money every year: choose *More info*, then *Run anyway*.

**Mac:** open **MeowerSIP-mac.dmg** and drag the app into Applications. macOS blocks the first start:
go to System Settings → Privacy & Security and choose *Open Anyway*. Then allow the microphone.

**Linux:** `sudo apt install ./MeowerSIP-linux.deb`

On a computer, choose *Use a setup code* and paste the link that *Copy as link* on the FreePBX page
gives you. A headset is best: with speakers, the other side may hear an echo.

## Set up your phone system

Let an AI assistant that can work on your server do it, such as Claude Code or ChatGPT Codex.
Take the prompt that fits, fill in the ⟨…⟩ parts and paste it.

### New server: everything in one prompt

For an empty machine with **Debian 12** (64-bit Intel or AMD), at home or rented. It installs
FreePBX, your extensions, encryption and Meower. You create the FreePBX login yourself when asked.

```text
Set up a complete FreePBX phone system for the Meower SIP app on my new, empty Debian 12 server. You can run commands on it as root: ⟨ssh root@203.0.113.5⟩.

Name phones use to reach it: ⟨pbx.example.org⟩
Extensions: ⟨110 Anna Weber, 111 Ion Rusu⟩
Phones are used: ⟨only at home / also outside, over a VPN / also outside, without a VPN⟩
I open the FreePBX page from: ⟨my home network 192.168.1.0/24⟩
Phone line provider: ⟨none, only calls between us / name of the provider⟩
Countries we may call: ⟨Germany, Romania⟩
Meower features: ⟨company directory, voicemail list, Live Voicemail, Ask Reason for Calling, ringing when closed: keep what you want⟩
Language and time zone: ⟨German, Europe/Berlin⟩

Get the instructions with:
git clone --depth 1 https://github.com/star-glower/meower-sip /root/meower-sip
(install git first if it is missing). Read skills/meower-sip-setup/SKILL.md, then references/new-server.md, and follow them exactly.

First check that the machine really is empty and suitable. If anything is already running on it, stop and tell me. Ask me everything you still need in one message, then work through to the end on your own. Stop only where I have to do something myself, and before opening any port to the internet.

The FreePBX page must never be open to the internet. Never ask me for the FreePBX login or my provider's password, and do not show passwords. At the end, test it with me, then tell me how to connect my phones, which ports are open and why, what is untested, and how to keep it up to date.
```

### Server already in use: look first, break nothing

For a FreePBX that people already make calls with. The assistant only looks at first, tells you
what it found and what it would change, and waits for your yes.

```text
Add the Meower SIP app to my FreePBX server without breaking anything. People use this phone system every day. You can run commands on it: ⟨ssh root@pbx.example.org⟩.

Name phones use to reach it: ⟨pbx.example.org, or "find out"⟩
I want to use: ⟨company directory, voicemail list, Live Voicemail, Ask Reason for Calling, ringing when closed: keep what you want⟩
For these extensions: ⟨110 and 111, or a new one: 114 Anna's mobile⟩
Calls may be interrupted for a minute: ⟨today after 20:00⟩

Get the instructions with:
git clone --depth 1 https://github.com/star-glower/meower-sip /root/meower-sip
Read skills/meower-sip-setup/SKILL.md, then references/existing-server.md, and follow them exactly.

Start by checking what exists, and change nothing yet: versions, extensions, outside lines, encryption, certificates, firewall, files changed by hand, backups, and anything of Meower that is already there. Then tell me in plain words what you found, what you would add, which existing things that touches, and how to undo it. Wait for my yes.

After that, back up first. Keep every setting that works, even if you would have done it differently. Change one thing at a time and check after each that the phones from before are still connected; if not, undo it. Do not update or restart anything I did not agree to, do not open ports without asking, and do not show passwords.

At the end compare the server with how it was before, explain every difference, and tell me which calls to test, starting with the old phones.
```

### Then, on your phone

1. Open **Connectivity → Meower SIP** in FreePBX.
2. Press **Set up phone** next to an extension and scan the code in the app.

The app also works with a server that has none of this: choose **Enter details myself** and type
the server, the extension and its Secret (Applications → Extensions).

### The FreePBX page

![The Meower SIP page in FreePBX](docs/images/freepbx.png)

Every feature is a switch here. **Check** at the bottom tells you what is missing. The page
speaks the app's four languages and takes over whatever was set up by hand before. Both prompts
install it.

**By hand**, on the server as root:

```sh
fwconsole ma downloadinstall https://github.com/star-glower/meower-sip/releases/latest/download/meowersip.tgz
fwconsole reload
```

Or in the browser: **Admin → Module Admin → Upload modules**, "Download (From Web)", with the
same address. FreePBX calls the module unsigned, because only Sangoma can sign modules. The same
command updates it.

It needs FreePBX 17. [For older versions](skills/meower-sip-setup/SKILL.md) each feature can
still be set up by hand.

### Company directory

Typing `1` suggests `110 Anna`. Names and extension numbers only, behind an access key.

**On the page:** switch on *Company directory*, then scan the phone's code again.
[Details](skills/meower-sip-setup/references/directory.md)

### Voicemail list

See who left a message, play it and delete it, right in the Voicemail tab. Each extension has its
own key.

**On the page:** switch on *Voicemail list* for the extension, then scan its code again.
[Details](skills/meower-sip-setup/references/voicemail-list.md)

### Live Voicemail

While someone leaves a message your phone rings: listen without being heard, and pick up if it
matters. Sound only, no transcript.

**On the page:** switch on *Live Voicemail* for the extension, then **Apply Config**.
[Details](skills/meower-sip-setup/references/live-voicemail.md)

### Ask Reason for Calling

While a call rings, press **Ask reason for calling**: the caller says why, your phone rings
again, you hear it, then accept, send to voicemail or decline. It can also ask every caller on
outside lines you choose.

**On the page:** switch on the button, choose the question, and under *Outside lines* pick who
is asked automatically. Then **Apply Config** and reopen the app.
[Details](skills/meower-sip-setup/references/screening.md)

The question is best in your own voice and language. This has it recorded for you:

```text
You can run commands on my FreePBX server (over SSH). The Meower SIP page is installed. Give its "Ask Reason for Calling" a question in ⟨German⟩.

Get the instructions with:
git clone --depth 1 https://github.com/star-glower/meower-sip /root/meower-sip
Read skills/meower-sip-setup/SKILL.md, then the section "The question" in references/screening.md, and follow them exactly.

If a free voice that runs on the server itself exists for my language, use it and play me the
result by calling extension ⟨110⟩. Otherwise tell me how to record it with my phone. At the end
tell me what to choose on the page, what you changed, and how to undo it.
```

### Ringing when the app is closed

**Android** does this by itself: leave *Stay reachable* on in the app's settings and allow what
it asks for.

**Computers** ring as long as the app runs. Leave *Keep running in the background* on, so that closing the
window only puts it next to the clock, and switch on *Start when I log in*. Some Linux desktops
have no place next to the clock; there the window is minimised instead.

**iPhone:** your server sends a loud alert through your own
[Bark](https://github.com/Finb/Bark) server; tap it and Meower takes the call. It is a
notification, not the iPhone's call screen, and it is free: no paid Apple account.
Bark has to run somewhere first:

```text
You can run commands on my FreePBX server (over SSH). The Meower SIP page is installed. Set up a Bark server, so that my iPhone rings when Meower SIP is closed.

My extension is ⟨110⟩. Phones reach the server as ⟨pbx.example.org⟩.

Get the instructions with:
git clone --depth 1 https://github.com/star-glower/meower-sip /root/meower-sip
Read skills/meower-sip-setup/SKILL.md, then references/alerts.md, and follow them exactly.

Back up before changing anything. Do not expose the FreePBX web page to the internet, and
ask me before opening any firewall port. At the end tell me what to do in the Bark app and on
the Meower SIP page, what you changed, what is untested, and how to undo it.
```

**On the page:** switch on *Rings when closed*, paste the address from the Bark app and press
**Send a test**. [Details](skills/meower-sip-setup/references/alerts.md)

### Something does not work

Press **Check now** on the page first. If that does not help:

```text
You can run commands on my FreePBX server (over SSH). Meower SIP has a problem: ⟨what you did, what happened, what the app or the page's Check says⟩.

Get the instructions with:
git clone --depth 1 https://github.com/star-glower/meower-sip /root/meower-sip
Read skills/meower-sip-setup/SKILL.md, then references/freepbx-page.md and the guide for the feature concerned.

Only look at first: logs, settings and test calls. Then explain the cause in plain words and
ask me before changing anything.
```

### Use it as a skill

[`skills/meower-sip-setup`](skills/meower-sip-setup/SKILL.md) is a ready-made skill. Copy the
folder into your assistant's skills folder (for Claude Code, `~/.claude/skills/`), or upload it
where your assistant accepts skills. Then just ask, for example "put Meower SIP on my PBX".

## Encryption

Meower uses TLS by default, which FreePBX does not switch on by itself. The prompts above set it
up. By hand:

1. Settings → Asterisk SIP Settings → SIP Settings [chan_pjsip]: switch on **tls**, choose a
   certificate from Certificate Management, set *SSL Method* to **tlsv1_2** and *Verify Client*
   to **No**. "Default" is too old for phones of today. Then run `fwconsole restart`.
2. That protects who you call. For the voice too, open the extension's **Advanced** tab: *Media
   Encryption* **SRTP via in-SDP**, and *Allow Non-Encrypted Media* **Yes** if other phones share
   the extension.

Or choose UDP in the app; that is not encrypted, so keep it to your own network or a VPN.

## Build your own copy

Fork the repository; the workflows run in your fork and build everything.

- **iPhone:** change `MEOWER_BUNDLE_ID` in `project.yml` to your own identifier before signing.
- **Android:** an app can only be updated by a build signed with the same key. Make one with
  `keytool -genkeypair -keystore meower.keystore -alias meower -keyalg RSA -keysize 3072 -validity 10000`
  and save it in the repository's secrets: `ANDROID_KEYSTORE_BASE64` (the file, from
  `base64 -w0 meower.keystore`) and `ANDROID_KEYSTORE_PASSWORD`. Keep a copy of the file. Without
  these, every build gets a throwaway key.

## Not for emergency calls

Do not rely on this app to reach emergency services.

## Licence and trademarks

The apps are Apache-2.0, see [LICENSE](LICENSE). The server files in `companion/` are
AGPL-3.0. Included parts keep their own licences, listed in the app under About: libre, baresip,
Opus and libg722 their permissive terms, OpenSSL and the Android libraries Apache-2.0, Skia BSD-3-Clause, and the
certificate list `App/Resources/cacert.pem` (Mozilla's roots, via certifi) MPL-2.0. The
computer apps come with an unmodified OpenJDK runtime (Eclipse Temurin, GPL-2.0 with the Classpath
Exception), which is separate from the app. The creator's
profile picture on the About page is not covered by these licences.

This is an independent project. It is not affiliated with or endorsed by Sangoma, the FreePBX
project, Apple, Google or Microsoft.
