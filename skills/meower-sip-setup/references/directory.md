# Company directory

One small script on your FreePBX server lets the app show everyone's extension and name,
so typing `1` suggests `110 Anna`.

It is read-only. It returns extension numbers and display names, nothing else, and only
to someone who has the access key.

## Install (about two minutes)

Log in to the FreePBX server with SSH as root, then run:

```sh
mkdir -p /var/www/html/meower
curl -fsSL -o /var/www/html/meower/meower-directory.php \
  https://raw.githubusercontent.com/star-glower/meower-sip/claude/initial-app/companion/meower-directory.php
openssl rand -hex 24 > /etc/asterisk/meower-directory.key
chown -R asterisk:asterisk /var/www/html/meower /etc/asterisk/meower-directory.key
chmod 600 /etc/asterisk/meower-directory.key
cat /etc/asterisk/meower-directory.key
```

The last line prints your access key.

## In the app

Settings → Add the phone directory:

- **Address:** your server's name, for example `pbx.example.org`
- **Access key:** the line printed above

Pull down on **People** to sync again. The app also syncs by itself when you open it, at most once an hour.

## Good to know

- Use HTTPS. Plain `http://` works only from your own network.
- Do **not** open the FreePBX web page to the whole internet for this. Reach it on your
  own network or over a VPN.
- Everyone with the key sees the whole list. To change the key, run the `openssl` line
  again and enter the new key in the app.
- "The server refused the access key": the key differs. "The answer was not a directory":
  check that the key file exists and belongs to the user Apache runs as (normally `asterisk`).

## Remove

```sh
rm -r /var/www/html/meower /etc/asterisk/meower-directory.key
```

The script is AGPL-3.0, see [the licence](../../../companion/LICENSE).
