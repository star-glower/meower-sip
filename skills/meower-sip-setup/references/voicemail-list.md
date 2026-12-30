# Voicemail list

One small script on your FreePBX server lets the app show your messages: who called, when, and
how long, with playback and delete. Without it the app only shows how many are new and calls the
mailbox.

Each mailbox has its **own** key. A key opens that one mailbox and nothing else. Never reuse the
directory key, and never use the SIP password.

## Install

Log in to the FreePBX server with SSH as root. Replace `110` with the extension.

```sh
mkdir -p /var/www/html/meower
# Until this feature is released, the file is on the preview branch.
curl -fsSL -o /var/www/html/meower/meower-voicemail.php \
  https://raw.githubusercontent.com/star-glower/meower-sip/claude/next-preview/companion/meower-voicemail.php
touch /etc/asterisk/meower-voicemail.keys
chown -R asterisk:asterisk /var/www/html/meower /etc/asterisk/meower-voicemail.keys
chmod 600 /etc/asterisk/meower-voicemail.keys
echo "110:$(openssl rand -hex 24)" >> /etc/asterisk/meower-voicemail.keys
grep '^110:' /etc/asterisk/meower-voicemail.keys
```

The last line prints the mailbox and its key; the key is the part after the colon. For another
extension, add one more line the same way. The extension needs voicemail switched on
(**Applications → Extensions → Voicemail**).

## In the app

**Voicemail** tab → **Show my messages here**:

- **Address:** your server's name, for example `pbx.example.org`
- **Access key:** the key for your own extension

## Test

Leave a message on the extension from another phone. Pull down on **Voicemail**: it appears with
the caller. Play it (the new-message dot disappears), then delete it. Check that the message light
on a desk phone, or `asterisk -rx "voicemail show users"`, shows the same count as the app.

## Good to know

- Use HTTPS. Plain `http://` works only from your own network.
- Do **not** open the FreePBX web page to the whole internet for this. Reach it on your own
  network or over a VPN.
- Deleting in the app deletes on the server. There is no trash folder.
- The app shows new and heard messages (`INBOX` and `Old`), not other folders.
- "The server refused the access key": the key is not the one on this extension's line.
  "Your server could not provide the messages": check that the key file exists and belongs to
  the user Apache runs as (normally `asterisk`).
- Messages list but delete fails: look for `meower-voicemail` in the Apache error log.
- To change a key, replace its line and enter the new one in the app.

## Remove

```sh
rm /var/www/html/meower/meower-voicemail.php /etc/asterisk/meower-voicemail.keys
```

The script is AGPL-3.0, see [the licence](../../../companion/LICENSE).
