# Live Voicemail

While a caller is leaving a message, the phone rings and shows **Live voicemail**. Tap
**Listen** to hear them; they cannot hear you. Tap **Pick up** to take the call, or ignore it.
The message is saved by Asterisk's ordinary voicemail. If you pick up, what was said until
then stays in the mailbox.

**Know before you start**

- This works with sound, not with a written transcript.
- On an iPhone with Meower closed it needs [alerts](alerts.md). Android needs nothing.
- The extension needs voicemail switched on.
- Listening to a message while it is left may need the caller to be told. Check the law where
  you are and say it in your greeting, for example: "You have reached my voicemail. I may be
  listening and pick up."

## On the Meower SIP page

Switch on **Live Voicemail** in the extension's row, then **Apply Config**. The extension's No Answer
and Not Reachable destinations now lead to it, and go back to what they were when it is switched off.
**Busy** stays as it is, so that declining a call does not ring again.

Then make the test calls below.

## By hand

Only for a server without [the Meower SIP page](freepbx-page.md).

### 1. Add the dialplan

Needs `meower-wake.conf` ("By hand" in [alerts.md](alerts.md); Bark itself is optional).

```sh
mkdir -p /etc/asterisk/meower
cp /root/meower-sip/companion/wake/meower-wake.conf /etc/asterisk/meower/
cp /root/meower-sip/companion/live-voicemail/meower-live.conf /etc/asterisk/meower/
for f in meower-wake meower-live; do
  grep -q "meower/$f.conf" /etc/asterisk/extensions_custom.conf ||
    echo "#include meower/$f.conf" >> /etc/asterisk/extensions_custom.conf
done
chown -R asterisk:asterisk /etc/asterisk/meower
fwconsole reload
```

### 2. Send unanswered calls to it

In FreePBX:

1. **Admin → Custom Destinations → Add**: Target `meower-live,110,1`, description
   "Live voicemail 110".
2. **Applications → Extensions → 110 → Advanced → Optional Destinations**: set **No Answer**
   and **Not Reachable** to *Custom Destinations → Live voicemail 110*.
   Leave **Busy** as it is, so that declining a call does not ring you again.
3. **Submit**, then **Apply Config**.

To change the words of the alert while the app is closed:
`asterisk -rx 'database put meower-live-text 110 "Spricht auf die Mailbox"'`

## Test

1. Call 110 and do not answer.
2. When the greeting starts, the phone rings again, marked Live voicemail.
3. Tap Listen, speak on the calling phone after the beep: you hear it on your phone.
4. Tap Pick up: both sides hear each other.
5. Call again and ignore it: the message is in the mailbox (`*97`).

## Remove (by hand)

Set both Optional Destinations back to *Unset*, delete the Custom Destination, then:

```sh
sed -i '/meower\/meower-live.conf/d' /etc/asterisk/extensions_custom.conf
rm /etc/asterisk/meower/meower-live.conf
fwconsole reload
```
