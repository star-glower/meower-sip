# Adding Meower to a server people already use

The phone system works today, and it must still work afterwards. So: look, report, agree, back up,
change one thing at a time, compare. **Until the person has said yes in step 3, change nothing.**

## 1. Look

Downloading the files and looking changes nothing on the phone system:

```sh
git clone --depth 1 https://github.com/star-glower/meower-sip /root/meower-sip
cd /root/meower-sip/companion/freepbx
./survey.sh > /root/meower-before.txt; cat /root/meower-before.txt
```

If the folder is there already, update it with `git -C /root/meower-sip pull`. The survey lists
versions, extensions, outside lines, transports, certificates, open ports, files changed by hand,
backups and what exists of Meower. It prints no passwords. Look closer where it shows something
unusual, still only reading:

```sh
cat /etc/asterisk/extensions_custom.conf /etc/asterisk/pjsip*_custom*.conf
asterisk -rx "pjsip show contacts"; asterisk -rx "core show channels"
ls -a /var/www/html; ls /etc/apache2/sites-enabled /etc/apache2/conf-enabled; crontab -l
```

## 2. What the survey means

| It shows | Then |
|---|---|
| FreePBX 17 | Go on, with the page |
| FreePBX 16 or older | No page. The features can be set up by hand, see each guide. **Do not upgrade FreePBX** as part of this; offer it as a separate job |
| Not FreePBX at all, only Asterisk | Stop and say so |
| Meower page installed | Nothing to install. Compare its version with the latest release, offer the update, go on with step 5 |
| `meower` lines in `extensions_custom.conf`, no page | Set up by hand before. The page takes it over: keys and alerts stay valid |
| Another `/meower` folder in the web root or its own `[meower-…]` dialplan | Not ours. Show it to the person before anything else |
| Extensions of kind `sip` or `iax2` | Meower needs `pjsip`. **Do not convert** one with a desk phone on it; add a new extension instead |
| TLS already on | Keep it and its port, certificate and settings. If phones cannot connect, see "TLS is on, but" below |
| Only UDP or TCP | Fine for desk phones, leave it on. TLS can be added next to it |
| Ports or addresses other than the usual | On purpose, until the person says otherwise |
| "No answer goes to" something other than `-` | Live Voicemail would replace it for that extension while switched on. Name this before switching |
| Active calls | Wait with everything that needs a restart |

## 3. Report, and ask once

In plain words and in one message:

1. What is there, in a few lines, with anything that looks broken or unsafe *already*. Do not
   repair it without being asked.
2. What you would add for what they want, and **which existing thing each step touches**.
3. What interrupts calls: only `fwconsole restart`, needed once if TLS is new. Suggest a time.
4. What you need to know: the name phones use, which extensions, new or existing ones.
5. How each step is undone.

For an extension that already has a desk phone: the app can share it if **Max Contacts** is high
enough, and both ring. That is a change to a working extension, so ask. The safest first try is a
new extension just for the app.

Wait for the yes. Leave out whatever they do not agree to.

## 4. Back up

Offer the hoster's snapshot, or a job under Admin → Backup & Restore if there is one
(`fwconsole backup --list`, `--backup=ID`). In any case:

```sh
umask 077; B=/root/meower-backup-$(date +%Y%m%d-%H%M); mkdir "$B"
mysqldump --single-transaction --databases asterisk > "$B/asterisk.sql"
tar -czf "$B/files.tgz" /etc/asterisk /etc/apache2 /var/lib/asterisk/astdb.sqlite3 /var/spool/asterisk/voicemail 2>/dev/null
ls -lh "$B"; tail -1 "$B/asterisk.sql"       # must end with "Dump completed"
```

It contains passwords: leave it on the server, readable by root only. The database may have another
name; `grep AMPDBNAME /etc/freepbx.conf` tells. Do not go on without a backup you have looked at.

## 5. Change, one step at a time

After **every** step: `fwconsole reload` without errors, `asterisk -rx "pjsip show contacts"` still
shows the phones from before, and the log has no new errors. If not, undo this step before the next.

```sh
fwconsole ma downloadinstall https://github.com/star-glower/meower-sip/releases/latest/download/meowersip.tgz
fwconsole reload
php setup.php status
```

`setup.php` presses the same switches as the page. It refuses to overwrite extensions, TLS or
address settings that exist, and says so. If it refuses, that is an answer: tell the person, do not
work around it.

```sh
php setup.php host pbx.example.org
php setup.php directory on
php setup.php extension 114 "Anna's mobile"   # only if a new one was agreed
php setup.php list 114 on
php setup.php live 114 on
fwconsole reload
```

**TLS**, if it is missing and wanted. Look for a certificate first (`fwconsole certificates --list`);
use one that is valid for the name phones use. Do not change which one is the default, and do not
renew or replace one that is in use. For a new one see "Encryption" in
[new-server.md](new-server.md).

```sh
php setup.php tls pbx.example.org
asterisk -rx "core show channels"             # 0 active calls
fwconsole restart                             # at the agreed time
```

**TLS is on, but** the app cannot connect: Settings → Asterisk SIP Settings → SIP Settings
[chan_pjsip], section TLS/SSL/SRTP. *SSL Method* "Default" means TLS 1.0, which phones of today
refuse; `tlsv1_2` is right. *Verify Client* must be No, because phones have no certificate of their
own. Ask first: very old desk phones on TLS may depend on it.

**Encrypted voice** is off for extensions made with FreePBX's own form. `php setup.php encrypt 110`
switches it on where the phone can, and still allows the others. Ask before doing it to an extension
with a desk phone, one at a time, with a test call each.

**Do not**, unless the person asked for exactly that: update FreePBX, its modules, Asterisk or the
system; restart the machine; touch trunks, routes or the firewall; switch off UDP or `5060`; edit
files that FreePBX generates; delete anything you did not add.

If the FreePBX page can be opened from the whole internet, say so clearly and offer the rule in
step 4 of [new-server.md](new-server.md). On a server in use, find out first who opens it from
where, including the user portal (`/ucp`) and phones that load their settings from it.

## 6. Compare, and test

```sh
./survey.sh > /root/meower-after.txt
diff /root/meower-before.txt /root/meower-after.txt
```

**Every line of the difference must be something the person agreed to**, apart from who is connected
and calls in progress. Anything else: undo it, or explain it.

Then ask them to test the old things first: a call between two desk phones, one from outside, one to
the outside, a voicemail. Then the app: scan the code, call `*43`, call a desk phone and back.

## 7. Undo

| Added | Undo |
|---|---|
| The page and its features | `fwconsole ma uninstall meowersip && fwconsole ma delete meowersip && fwconsole reload`; extensions and routes go back to what they were |
| A new extension | Applications → Extensions → delete it |
| TLS | Settings → Asterisk SIP Settings → SIP Settings [chan_pjsip]: switch off the tls transport; `fwconsole restart` |
| Encrypted voice | the extension's Advanced tab: *Media Encryption* None, *Allow Non-Encrypted Media* No |

The backup is the last resort. Restoring the database throws away everything changed since,
including new voicemail settings, so ask before using it.
