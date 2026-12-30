# Ringing when the app is closed (iPhone)

Android does not need this: with *Stay reachable* on in its settings, the app rings by itself.

iPhone apps may not stay connected in the background, and Apple's call notifications need a paid
developer account. This free route uses [Bark](https://github.com/Finb/Bark), an open-source
notification app from the App Store, with your own copy of
[bark-server](https://github.com/Finb/bark-server).

```
call → your PBX → phone not connected → alert to your iPhone (rings 30 s)
     → you tap it → Meower opens and connects → the call rings → Answer
```

**Know before you start**

- This is a loud notification, not the iPhone's call screen. You tap it, then tap Answer.
- The caller's name and number pass through your Bark server and Apple's notification service.
- After tapping, the iPhone must be able to reach the PBX as usual (same network, VPN, or a PBX
  that is reachable from outside).

## 1. Run bark-server

Any always-on Linux machine works, including the PBX itself. This example runs it on the PBX.

```sh
useradd --system --home /var/lib/bark-server --create-home --shell /usr/sbin/nologin bark
curl -fsSL -o /usr/local/bin/bark-server \
  https://github.com/Finb/bark-server/releases/latest/download/bark-server_linux_amd64   # or _linux_arm64
chmod 755 /usr/local/bin/bark-server
```

**Use HTTPS.** Either put it behind a reverse proxy you already run, or give it the certificate
FreePBX's Certificate Management holds (look in `/etc/asterisk/keys/`; you need the full chain
and its key). Copy them so the `bark` user can read them, and repeat the copy when the
certificate renews, for example from a weekly cron job:

```sh
mkdir -p /etc/bark-server
install -m 640 -g bark /etc/asterisk/keys/NAME-fullchain.crt /etc/bark-server/cert.pem
install -m 640 -g bark /etc/asterisk/keys/NAME.key /etc/bark-server/key.pem
```

`/etc/systemd/system/bark-server.service`:

```ini
[Unit]
Description=Bark server
After=network.target

[Service]
User=bark
ExecStart=/usr/local/bin/bark-server --addr 0.0.0.0:8090 --data /var/lib/bark-server \
  --cert /etc/bark-server/cert.pem --key /etc/bark-server/key.pem
Restart=always

[Install]
WantedBy=multi-user.target
```

```sh
systemctl enable --now bark-server
curl https://pbx.example.org:8090/ping
```

The iPhone only needs to reach port 8090 when it adds the server (and now and then when Apple
renews its notification token), so a VPN or your own network is enough. Anyone who can reach
the port can register a device of their own, so do not open it wider than you need.

## 2. On the iPhone

1. Install **Bark** from the App Store and allow notifications (and Critical Alerts, if you want
   calls to ring through Silent mode and Focus).
2. In Bark, add your server: `https://pbx.example.org:8090`.
3. Copy the test address Bark shows. It looks like `https://pbx.example.org:8090/AbCdEf123`.
   Your **alert address** is that, without anything after the key.

## 3. On the Meower SIP page

1. Switch on **Rings when closed** in the extension's row.
2. Paste the alert address. Choose whether it may ring on silent, and change the texts if you like.
3. **Send a test**: the iPhone should ring.
4. **Switch on**, then **Apply Config**.

Set the extension's **Ring Time** (Applications → Extensions → Advanced) to 45 seconds, so there is
time to tap the alert.

## By hand

Only for a server without [the Meower SIP page](freepbx-page.md). In place of step 3:

### Add the dialplan

```sh
mkdir -p /etc/asterisk/meower
cp /root/meower-sip/companion/wake/meower-wake.conf /etc/asterisk/meower/
grep -q 'meower/meower-wake.conf' /etc/asterisk/extensions_custom.conf ||
  echo '#include meower/meower-wake.conf' >> /etc/asterisk/extensions_custom.conf
chown -R asterisk:asterisk /etc/asterisk/meower
fwconsole reload
asterisk -rx "database put meower-push 110 https://pbx.example.org:8090/AbCdEf123"
```

Optional settings, per extension:

```sh
asterisk -rx 'database put meower-push-level 110 critical'          # rings even on silent
asterisk -rx 'database put meower-push-text 110 "Zum Annehmen tippen"'
asterisk -rx 'database put meower-push-missed 110 "Verpasster Anruf"'
```

### Send the extension through it

In FreePBX: **Applications → Extensions → 110 → Advanced**

| Field | Value |
|---|---|
| Dial | `Local/110@meower-wake` |
| Hint Override | `PJSIP/110` |
| Ring Time | `45` |

**Submit**, then **Apply Config**. "Hint Override" keeps the busy lamps of other phones correct.
Check it took: `asterisk -rx "database get DEVICE/110 dial"` shows `Local/110@meower-wake`.

If the page has no "Dial" field, back up first and use:

```sh
mysql asterisk -e "UPDATE devices SET dial='Local/110@meower-wake' WHERE id='110'"
fwconsole reload
```

## Test

1. Close Meower on the iPhone (swipe it away).
2. Call 110 from another phone. The iPhone should ring with a Bark alert.
3. Tap it. Meower opens and the call appears within a few seconds. Answer.
4. Repeat and do not tap: the alert should turn into "Missed call".

Nothing happens? `asterisk -rx "database show meower-push"`, then watch
`tail -f /var/log/asterisk/full` during a call and look for `meower-wake`.

## Remove

On the page, switch **Rings when closed** off, then `systemctl disable --now bark-server`. By hand:

Set **Dial** back to `PJSIP/110`, clear Hint Override, then:

```sh
asterisk -rx 'database deltree meower-push'
sed -i '/meower\/meower-wake.conf/d' /etc/asterisk/extensions_custom.conf
rm /etc/asterisk/meower/meower-wake.conf
fwconsole reload
systemctl disable --now bark-server
```

Keep `meower-wake.conf` if Live Voicemail or Ask Reason for Calling still use it.
