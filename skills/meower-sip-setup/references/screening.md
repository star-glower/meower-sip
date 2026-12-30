# Ask Reason for Calling

The caller is asked to say who they are and why they are calling. The phone then rings, and
when you answer you hear their words first, with three buttons: **Accept**, **Voicemail**,
**Decline**. A caller who says nothing still rings through, as an ordinary call.

It works in two ways, and you can use both:

- **The button.** While any call rings, from a colleague or from outside, the app shows
  **Ask reason for calling**. Press it and the server asks the caller, then rings you again.
- **Automatically**, for every caller on inbound routes you choose.

The app hides the button until the server is ready.

**Know before you start**

- You hear the recording; there is no written transcript.
- The button is on the app's own call screen. Apple's call screen, on a locked iPhone, and
  Android's notification only offer answer and decline.
- After pressing the button on an iPhone, keep the app open. If you leave it, you need
  [alerts](alerts.md) to be told when the caller is ready.
- The screened call goes straight to the one extension, skipping its Follow Me and forwarding.
  Ring groups and queues are not supported.
- The PBX answers the call to ask the question, so an outside caller may be charged from then on.
- Recording callers may need them to be told. The prompt below does that; check your law.
- The recording is deleted as soon as the call is decided.

## On the Meower SIP page

1. Under **For everyone**, switch on the **Ask reason for calling** button and choose the question
   (see below).
2. For automatic asking, go to **Outside lines** and choose *Ask, then ring …* for a route. *As set
   in FreePBX* brings the old destination back.
3. Numbers under **Never ask these numbers** ring straight through.
4. **Apply Config**, then close and reopen the app.

The switch belongs to the whole system: every Meower app then has the button.

## The question

The built-in prompt only asks for a name, in English. A better one, for example:

- **English:** "Hello. What you say now is recorded and played to the person you are calling.
  Please say your name and why you are calling."
- **Deutsch:** „Hallo. Was Sie jetzt sagen, wird aufgenommen und der angerufenen Person
  vorgespielt. Bitte nennen Sie Ihren Namen und den Grund Ihres Anrufs."
- **Русский:** «Здравствуйте. Ваши слова будут записаны и проиграны тому, кому вы звоните.
  Назовите своё имя и причину звонка.»
- **Română:** „Bună ziua. Ce spuneți acum este înregistrat și redat persoanei pe care o sunați.
  Spuneți numele și motivul apelului.”

Three ways to get it, best first:

1. **The person's own voice.** Admin → System Recordings → Add Recording → *Record Over Extension*:
   FreePBX calls the phone, and they read the text out.
2. **A voice on the server**, if they prefer one. [Piper](https://github.com/OHF-Voice/piper1-gpl) runs
   without the internet and has German, Russian, Romanian and English voices; check the licence of
   the voice. Install it in a Python environment of its own, not into the system. Turn the result
   into what telephones use with `sox in.wav -r 16000 -c 1 -b 16 ask-reason.wav`, and give the file
   to the person to upload under System Recordings, so that FreePBX knows about it.
3. **A finished sound file**, uploaded under System Recordings.

Name it `ask-reason`. Then choose it on the Meower SIP page under **The question callers hear**, and
listen to it once with a test call. By hand instead:

```sh
asterisk -rx 'database put meower-screen-prompt 110 custom/ask-reason'
```

## By hand

Only for a server without [the Meower SIP page](freepbx-page.md).

### 1. Add the dialplan

Needs `meower-wake.conf` ("By hand" in [alerts.md](alerts.md); Bark itself is optional).

```sh
mkdir -p /etc/asterisk/meower
cp /root/meower-sip/companion/wake/meower-wake.conf /etc/asterisk/meower/
cp /root/meower-sip/companion/screening/meower-screen.conf /etc/asterisk/meower/
for f in meower-wake meower-screen; do
  grep -q "meower/$f.conf" /etc/asterisk/extensions_custom.conf ||
    echo "#include meower/$f.conf" >> /etc/asterisk/extensions_custom.conf
done
# Lets phones reach the button's code, *275 followed by their extension.
grep -q '^include => meower-ask' /etc/asterisk/extensions_custom.conf ||
  printf '\n[from-internal-custom]\ninclude => meower-ask\n' >> /etc/asterisk/extensions_custom.conf
chown -R asterisk:asterisk /etc/asterisk/meower
fwconsole reload
asterisk -rx 'core show hints' | grep meower-ask     # must list *275
asterisk -rx 'dialplan show *275110@from-internal'   # must show meower-ask
```

A second `[from-internal-custom]` heading is fine if the file already has one.

### 2. Automatic screening (optional)

Skip this if the button is all you want.

1. **Admin → Custom Destinations → Add**: Target `meower-screen,110,1`, description
   "Ask reason 110".
2. **Connectivity → Inbound Routes** → the chosen route → **Set Destination**:
   *Custom Destinations → Ask reason 110*. Note the old destination first.
3. **Submit**, then **Apply Config**.

Calls between extensions never go through inbound routes; for those there is the button.

### Options

```sh
# This number rings straight through, without the question (exactly as the trunk sends it):
asterisk -rx 'database put meower-screen-allow +4930123456 1'
# Unanswered screened calls get Live Voicemail instead of plain voicemail (install it first):
asterisk -rx 'database put meower-live 110 1'
```

## Test

1. Close and reopen the app, so it notices the server is ready.
2. Call the extension from another one. Press **Ask reason for calling**. The caller hears
   the question; answer it on that phone.
3. The phone rings again. Answer: you hear what was said, then you are connected.
4. Press the button again on a new call and stay silent: it rings as an ordinary call.
5. With automatic screening: call in from outside, then try **Voicemail** and **Decline**.

If the button does not appear, press **Check now** on the page, or run the two `asterisk -rx` checks
from the first step by hand. If pressing it
connects you to the caller instead, check `/var/log/asterisk/full` for `*275`.

## Remove (by hand)

Give any inbound route its old destination and delete the Custom Destination, then:

```sh
asterisk -rx 'database deltree meower-screen-allow'
asterisk -rx 'database deltree meower-screen-prompt'
sed -i '/meower\/meower-screen.conf/d; /^include => meower-ask/d' /etc/asterisk/extensions_custom.conf
rm /etc/asterisk/meower/meower-screen.conf
fwconsole reload
```

This has been tested with real calls on a FreePBX 17 test system. Report anything that behaves
differently.
