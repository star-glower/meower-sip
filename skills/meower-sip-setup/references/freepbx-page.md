# The Meower SIP page

For a server in use, work through [existing-server.md](existing-server.md); this page has the details.

A FreePBX 17 module. It puts **Connectivity → Meower SIP** into the menu, where the person sets up
phones and switches features on and off.

## 1. Install or update

```sh
fwconsole ma downloadinstall https://github.com/star-glower/meower-sip/releases/latest/download/meowersip.tgz
fwconsole reload
fwconsole ma list | grep -i meower      # Enabled
```

- FreePBX lists it as **unsigned**. That is expected: only Sangoma can sign modules. Tell the
  person, so the notice on the dashboard does not worry them.
- If the download is refused, build the same file from the clone:

```sh
/root/meower-sip/companion/freepbx/build.sh /tmp/meower-module
rm -rf /var/www/html/admin/modules/meowersip
tar -xzf /tmp/meower-module/meowersip.tgz -C /var/www/html/admin/modules/
fwconsole chown && fwconsole ma install meowersip && fwconsole reload
```

If features were set up by hand before, the page finds them: their switches are already on and their
keys and alert addresses stay valid. Compare before and after, and say so if anything is missing.

## 2. On the page

The person does this in the browser, on their own network or VPN:

1. **Server name for phones:** the name or address that works at home and away → **Save**.
2. Switch on what they want. **Apply Config** when FreePBX shows it.
3. **Check now** at the bottom.
4. **Set up phone** next to an extension, and scan the code in Meower: on first start, or under
   Settings → Scan setup code. Scan again after switching on the directory or the voicemail list,
   because the code carries their keys.

## 3. What Check may find

| Check says | Usual fix (ask before changing) |
|---|---|
| Only unencrypted connections | Settings → Asterisk SIP Settings → SIP Settings [chan_pjsip]: switch on a TLS transport, choose a certificate, set *SSL Method* to `tlsv1_2` ("Default" means TLS 1.0, which phones refuse) and *Verify Client* to No. `php companion/freepbx/setup.php tls NAME` in the clone does the same. Restart Asterisk when no calls are running: `fwconsole restart` |
| Phones will not trust the web certificate | Admin → Certificate Management: a real certificate (Let's Encrypt, or an imported one) for the server name, set as default; in System Admin or Apache use it for the web page |
| The directory cannot be read | The name does not lead to this server, or its web page answers on another port. Try from the server: `curl -v https://NAME/meower/meower-directory.php` (an "unauthorized" answer is right) |
| Asterisk has not loaded the features | **Apply Config**. Still there: `asterisk -rx "dialplan show meower-wake"` and look for errors in `/var/log/asterisk/full` |
| Asterisk is missing a part | `asterisk -rx "module show like NAME"`; load it, and remove a `noload` line for it from `modules.conf` if the person agrees |

From outside, phones also need the SIP port, the voice ports (RTP, see Asterisk SIP Settings) and,
for the directory and the voicemail list, the web port. A VPN avoids opening any of them. Never open
the web port to the whole internet: the FreePBX login is behind it.

## 4. A phone does not connect

```sh
asterisk -rx "pjsip show endpoint 110" | head -30
asterisk -rx "pjsip show contacts"
fail2ban-client status asterisk 2>/dev/null       # banned after wrong passwords?
grep -a "110" /var/log/asterisk/full | tail -40
```

- The app says what is wrong in its own words; ask the person to read it out.
- "No matching endpoint" in the log: the extension does not exist or is not PJSIP.
- "Failed to authenticate": scan the code again. It always carries the current secret.
- Nothing in the log at all: the phone does not reach the server. Name, port, firewall or VPN.
- An extension rings on one device only: raise **Max Contacts** (Applications → Extensions →
  Advanced) to the number of devices.

## Remove

```sh
fwconsole ma uninstall meowersip && fwconsole ma delete meowersip && fwconsole reload
```

This puts every extension and inbound route back as it was and deletes the keys and files. The
apps keep working for ordinary calls.
