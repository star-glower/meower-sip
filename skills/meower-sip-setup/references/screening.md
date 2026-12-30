# Ask Reason for Calling

The caller is asked to say who they are and why they are calling. The iPhone then rings; when
you answer you hear their words first, with three buttons: **Accept**, **Voicemail**,
**Decline**. A caller who says nothing still rings through, as an ordinary call.

**Know before you start**

- You hear the recording; there is no written transcript.
- Set it on the inbound route(s) you choose. Calls between extensions are not screened.
- Calls on such a route go straight to the one extension, skipping its Follow Me and
  forwarding. Ring groups and queues are not supported.
- The PBX answers the call to ask the question, so the caller may be charged from then on.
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
chown -R asterisk:asterisk /etc/asterisk/meower
fwconsole reload
```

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

## 3. Point a route at it

1. **Admin → Custom Destinations → Add**: Target `meower-screen,110,1`, description
   "Ask reason 110".
2. **Connectivity → Inbound Routes** → the chosen route → **Set Destination**:
   *Custom Destinations → Ask reason 110*. Note the old destination first.
3. **Submit**, then **Apply Config**.

## Options

```sh
# This number rings straight through, without the question (exactly as the trunk sends it):
asterisk -rx 'database put meower-screen-allow +4930123456 1'
# Unanswered screened calls get Live Voicemail instead of plain voicemail (install it first):
asterisk -rx 'database put meower-live 110 1'
```

## Test

1. Call in from an outside phone. You hear the question; answer it.
2. The iPhone rings. Answer: you hear what was said, then you are connected.
3. Call again and try **Voicemail**, then **Decline**.
4. Call again and stay silent: it rings as an ordinary call.

## Remove

Give the inbound route its old destination, delete the Custom Destination, then:

```sh
asterisk -rx 'database deltree meower-screen-allow'
asterisk -rx 'database deltree meower-screen-prompt'
sed -i '/meower\/meower-screen.conf/d' /etc/asterisk/extensions_custom.conf
rm /etc/asterisk/meower/meower-screen.conf
fwconsole reload
```
