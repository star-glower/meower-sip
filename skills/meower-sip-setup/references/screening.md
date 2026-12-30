# Ask Reason for Calling

The caller is asked to say who they are and why they are calling. The iPhone then rings, and
when you answer you hear their words first, with three buttons: **Accept**, **Voicemail**,
**Decline**. A caller who says nothing still rings through, as an ordinary call.

It works in two ways, and you can use both:

- **The button.** While any call rings, from a colleague or from outside, the app shows
  **Ask reason for calling**. Press it and the server asks the caller, then rings you again.
- **Automatically**, for every caller on inbound routes you choose.

Neither works until the server has the file from step 1. The app hides the button until then.

**Know before you start**

- You hear the recording; there is no written transcript.
- The button is on the app's own call screen. Apple's call screen, on a locked iPhone, only
  offers answer and decline.
- After pressing the button keep the app open. If you leave it, you need
  [alerts](alerts.md) to be told when the caller is ready.
- The screened call goes straight to the one extension, skipping its Follow Me and forwarding.
  Ring groups and queues are not supported.
- The PBX answers the call to ask the question, so an outside caller may be charged from then on.
- Recording callers may need them to be told. The prompt below does that; check your law.
- The recording is deleted as soon as the call is decided.

## 1. Add the dialplan

Needs `meower-wake.conf` (step 3 of [alerts.md](alerts.md); the Bark parts are optional).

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

## 2. Record the question

The built-in prompt only asks for a name. Record your own under **Admin → System Recordings**
and call it `ask-reason`, for example:

- **English:** "Hello. What you say now is recorded and played to the person you are calling.
  Please say your name and why you are calling."
- **Deutsch:** „Hallo. Was Sie jetzt sagen, wird aufgenommen und der angerufenen Person
  vorgespielt. Bitte nennen Sie Ihren Namen und den Grund Ihres Anrufs."
- **Русский:** «Здравствуйте. Ваши слова будут записаны и проиграны тому, кому вы звоните.
  Назовите своё имя и причину звонка.»
- **Română:** „Bună ziua. Ce spuneți acum este înregistrat și redat persoanei pe care o sunați.
  Spuneți numele și motivul apelului.”

```sh
asterisk -rx 'database put meower-screen-prompt 110 custom/ask-reason'
```

## 3. Automatic screening (optional)

Skip this if the button is all you want.

1. **Admin → Custom Destinations → Add**: Target `meower-screen,110,1`, description
   "Ask reason 110".
2. **Connectivity → Inbound Routes** → the chosen route → **Set Destination**:
   *Custom Destinations → Ask reason 110*. Note the old destination first.
3. **Submit**, then **Apply Config**.

Calls between extensions never go through inbound routes; for those there is the button.

## Options

```sh
# This number rings straight through, without the question (exactly as the trunk sends it):
asterisk -rx 'database put meower-screen-allow +4930123456 1'
# Unanswered screened calls get Live Voicemail instead of plain voicemail (install it first):
asterisk -rx 'database put meower-live 110 1'
```

## Test

1. Close and reopen the app, so it notices the server is ready.
2. Call the iPhone from another extension. Press **Ask reason for calling**. The caller hears
   the question; answer it on that phone.
3. The iPhone rings again. Answer: you hear what was said, then you are connected.
4. Press the button again on a new call and stay silent: it rings as an ordinary call.
5. With automatic screening: call in from outside, then try **Voicemail** and **Decline**.

If the button does not appear, run the two `asterisk -rx` checks from step 1. If pressing it
connects you to the caller instead, check `/var/log/asterisk/full` for `*275`.

## Remove

Give any inbound route its old destination and delete the Custom Destination, then:

```sh
asterisk -rx 'database deltree meower-screen-allow'
asterisk -rx 'database deltree meower-screen-prompt'
sed -i '/meower\/meower-screen.conf/d; /^include => meower-ask/d' /etc/asterisk/extensions_custom.conf
rm /etc/asterisk/meower/meower-screen.conf
fwconsole reload
```

This has been tested on plain Asterisk 20 with FreePBX's hand-off rules copied from its source,
not yet on a live FreePBX system. Report anything that behaves differently.
