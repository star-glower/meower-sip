#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-only
#
# Shows how a FreePBX server is set up. Changes nothing and prints no passwords. Run as root,
# once before a change and once after, and compare:
#
#   survey.sh > /root/before.txt;  … ;  survey.sh > /root/after.txt;  diff /root/before.txt /root/after.txt
set -u

title() { printf '\n== %s\n' "$1"; }
ask() { asterisk -rx "$1" 2>/dev/null; }
# Reads through FreePBX itself, so it needs no password.
sql() {
  php -r '$bootstrap_settings = ["freepbx_auth" => false, "skip_astman" => true];
    include "/etc/freepbx.conf";
    foreach (FreePBX::Database()->query($argv[1])->fetchAll(PDO::FETCH_NUM) as $row) {
      echo implode("  ", array_map(fn($v) => $v === null || $v === "" ? "-" : $v, $row)), "\n";
    }' "$1" 2>/dev/null || echo "(could not be read)"
}

title "System"
. /etc/os-release && echo "$PRETTY_NAME, $(uname -m), $(hostname -f 2>/dev/null || hostname)"
fwconsole -V 2>/dev/null | tail -1
asterisk -V
php -v | head -1
df -h / | tail -1 | awk '{print "disk free: " ($4)}' | sed 's/\.[0-9]*//'

title "FreePBX modules"
fwconsole ma list 2>/dev/null | awk -F'|' 'NF > 4 {gsub(/ /, "", $2); gsub(/ /, "", $3); gsub(/^ +| +$/, "", $4); print $2, $3, $4}'

title "Extensions (number, name, kind, voicemail, encryption, no answer goes to)"
sql "SELECT u.extension, u.name, d.tech, u.voicemail,
       (SELECT data FROM sip WHERE id = u.extension AND keyword = 'media_encryption'), u.noanswer_dest
     FROM users u LEFT JOIN devices d ON d.id = u.extension ORDER BY u.extension + 0"

title "Outside lines"
sql "SELECT 'trunk', name, tech, disabled FROM trunks ORDER BY trunkid"
sql "SELECT 'incoming', extension, cidnum, destination FROM incoming ORDER BY extension, cidnum"
sql "SELECT 'outgoing', name FROM outbound_routes ORDER BY route_id"

title "How phones connect"
ask "pjsip show transports" | awk '/^Transport: .*:[0-9]+ *$/ {print $2, $3, $NF}'
sql "SELECT \`key\`, val FROM kvstore_Sipsettings
     WHERE \`key\` IN ('binds', 'method', 'verify_client', 'pjsipcertid', 'externip', 'localnets', 'rtpstart', 'rtpend')
        OR \`key\` LIKE 'tlsport-%' OR \`key\` LIKE 'udpport-%' ORDER BY \`key\`"

title "Certificates"
sql "SELECT cid, basename, type, IF(\`default\`, 'default', '') FROM certman_certs ORDER BY cid"
for file in /etc/asterisk/keys/*.crt; do
  [ -r "$file" ] && echo "$(basename "$file"): $(openssl x509 -in "$file" -noout -enddate 2>/dev/null)"
done

title "Open ports on this machine"
ss -Hltnu | awk '{print $1, $5}' | grep -vE '127\.0\.0\.1|\[::1\]' | awk '{p=$2; sub(/.*:/, "", p); if (p + 0 < 32768) print $1, $2}' | sort -u

title "Firewall and fail2ban"
if [ -e /etc/asterisk/firewall.enabled ]; then echo "FreePBX firewall: on"; else echo "FreePBX firewall: off"; fi
iptables -S 2>/dev/null | sed -n 's/^-P /default: /p'
fail2ban-client status 2>/dev/null | sed -n 's/.*Jail list:[[:space:]]*/fail2ban: /p'

title "Changed by hand (size, checksum, file)"
for file in /etc/asterisk/*_custom.conf /etc/asterisk/*_override*.conf; do
  [ -s "$file" ] && echo "$(stat -c %s "$file") $(md5sum <"$file" | cut -c1-12) $file"
done

title "Backups"
fwconsole backup --list 2>/dev/null | grep '|' | grep -v 'Backup Name' || echo "none set up"

title "Meower SIP"
if [ -d /var/www/html/admin/modules/meowersip ]; then
  php "$(dirname "$0")/setup.php" status 2>&1
else
  echo "page not installed"
  grep -n meower /etc/asterisk/extensions_custom.conf 2>/dev/null
fi

title "In use right now"
ask "core show channels" | tail -2 | head -1
