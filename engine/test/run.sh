#!/usr/bin/env bash
# Calls a throw-away local Asterisk with the engine. Run engine/build.sh host first.
# Needs the asterisk, openssl, php and curl commands. Nothing outside a temp folder changes.
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
WORK=${MEOWER_ENGINE_WORK:-$here/../build}
tmp=$(mktemp -d)
conf="$tmp/etc/asterisk.conf"
pid=
alerts_pid=
php_pid=
# The engine will not call a loopback address, so use this machine's own one.
addr=$(hostname -I | awk '{print $1}')

cleanup() {
  [ -z "$pid" ] || kill "$pid" 2>/dev/null || true
  [ -z "$alerts_pid" ] || kill "$alerts_pid" 2>/dev/null || true
  [ -z "$php_pid" ] || kill "$php_pid" 2>/dev/null || true
  wait 2>/dev/null || true
  rm -rf "$tmp"
}
trap cleanup EXIT

mkdir -p "$tmp"/{etc,run,log,db,keys,spool/voicemail/default}

# A test certificate for this machine, and an unrelated one that must be refused.
for name in server other; do
  openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj "/CN=$name" \
    -addext "subjectAltName=IP:$addr" \
    -keyout "$tmp/keys/$name.key" -out "$tmp/keys/$name.pem" 2>/dev/null
done

cat >"$conf" <<EOF
[directories]
astetcdir => $tmp/etc
astrundir => $tmp/run
astlogdir => $tmp/log
astdbdir => $tmp/db
astspooldir => $tmp/spool
astdatadir => /usr/share/asterisk
astvarlibdir => /var/lib/asterisk
EOF
printf '[modules]\nautoload=yes\nnoload => chan_sip.so\nnoload => app_voicemail_imap.so\nnoload => app_voicemail_odbc.so\n' >"$tmp/etc/modules.conf"
printf '[general]\n' >"$tmp/etc/asterisk_general.conf"
printf '[general]\nenabled=yes\nbindaddr=127.0.0.1\nport=15038\n[test]\nsecret=test\nread=all\nwrite=all\n' >"$tmp/etc/manager.conf"
printf '[general]\nrtpstart=16000\nrtpend=16200\n' >"$tmp/etc/rtp.conf"
printf '[general]\nformat=wav\n[default]\n110 => 1234,Test\n111 => 1234,Test\n' >"$tmp/etc/voicemail.conf"
printf '[general]\n[default]\n' >"$tmp/etc/musiconhold.conf"
printf '[general]\n[logfiles]\nconsole => warning,error\nsip.log => verbose\n' >"$tmp/etc/logger.conf"

{
  cat <<EOF
[udp]
type=transport
protocol=udp
bind=$addr:15060
[tcp]
type=transport
protocol=tcp
bind=$addr:15060
[tls]
type=transport
protocol=tls
bind=$addr:15061
cert_file=$tmp/keys/server.pem
priv_key_file=$tmp/keys/server.key
method=tlsv1_2
EOF
  # 110 sends audio in clear, 111 insists on encryption.
  for ext in 110 111; do
    cat <<EOF
[$ext]
type=endpoint
context=test
disallow=all
allow=opus,g722,alaw,ulaw
auth=$ext
aors=$ext
rewrite_contact=yes
rtp_symmetric=yes
force_rport=yes
mwi_subscribe_replaces_unsolicited=yes
callerid=Test $ext <$ext>
media_encryption=$([ "$ext" = 111 ] && echo sdes || echo no)
[$ext]
type=auth
auth_type=userpass
username=$ext
password=test\;pass">word
[$ext]
type=aor
max_contacts=1
remove_existing=yes
mailboxes=$ext@default
EOF
  done
} >"$tmp/etc/pjsip.conf"

cat >"$tmp/etc/extensions.conf" <<'EOF'
[test]
exten => 600,1,Answer()
 same => n,Echo()
exten => 601,1,Busy(5)
exten => 602,1,Ringing()
 same => n,Wait(30)
exten => 603,1,Answer()
 same => n,Read(CODE,,3,,1,15)
 same => n,NoOp(CODE=${CODE})
 same => n,GotoIf($["${CODE}" = "42#"]?good)
 same => n,Hangup(21)
 same => n(good),Hangup(16)
exten => 604,1,Answer()
 same => n,Wait(30)
exten => 605,1,Answer()
 same => n,Dial(Local/604@test/n)
; A destination that rings before it answers, like a real extension.
exten => 606,1,Dial(Local/607@test/n)
exten => 607,1,Ringing()
 same => n,Wait(1)
 same => n,Answer()
 same => n,Wait(30)
exten => 611,1,Answer()
 same => n,Wait(5)
 same => n,Hangup()
; Lines to watch, switched with "devstate change" by watch.c.
exten => 700,hint,Custom:700
exten => 701,hint,Custom:701
include => meower-ask

; Where FreePBX 17 lets a phone hand a call to: numbers and star codes only.
[xfer-dest]
exten => _*X.,1,Dial(Local/${EXTEN}@test/n)

; Test callers for the features in companion/. Their name is deliberately awkward.
[callers]
exten => closed,1,Gosub(who,s,1)
 same => n,Dial(Local/110@meower-wake,50)
exten => screened,1,Gosub(who,s,1)
 same => n,Goto(meower-screen,110,1)
; An ordinary call, noting what the caller gets to hear.
exten => direct,1,Gosub(who,s,1)
 same => n,Set(__TRANSFER_CONTEXT=xfer-dest)
 same => n,MixMonitor(,t(${MW_HEARD}))
 same => n,Dial(Local/110@meower-wake,30)
exten => live,1,Gosub(who,s,1)
 same => n,Goto(meower-live,110,1)

[who]
exten => s,1,Set(CALLERID(num)=111)
 same => n,Set(CALLERID(name)=${BASE64_DECODE(QW5uLCAidGhlIiAoQmFrZXIpICYgQ287IDEwMCU=)})
 same => n,Return()
EOF
for part in wake/meower-wake screening/meower-screen live-voicemail/meower-live; do
  printf '#include "%s"\n' "$here/../../companion/$part.conf" >>"$tmp/etc/extensions.conf"
done

# One unheard voicemail for each extension.
for ext in 110 111; do
  box="$tmp/spool/voicemail/default/$ext/INBOX"
  mkdir -p "$box"
  printf '[message]\ncallerid="Ion Rusu" <111>\norigtime=1700000000\nmsg_id=1700000000-0000000%s\nduration=1\n' "${ext: -1}" >"$box/msg0000.txt"
  head -c 3200 /dev/zero >"$box/msg0000.wav"
done

asterisk -C "$conf" -f -vvv >"$tmp/log/console.log" 2>&1 &
pid=$!
for _ in $(seq 60); do
  asterisk -C "$conf" -rx 'core waitfullybooted' >/dev/null 2>&1 && break
  sleep 1
done

run() {
  echo "== $1"
  shift
  timeout 180 "$WORK/host/calltest" "$addr" "$@" "$tmp/rx.wav" "$conf" ||
    { echo "--- asterisk log"; tail -n 40 "$tmp/log/console.log"; exit 1; }
}

watch() {
  echo "== $1"
  shift
  "$WORK/host/watch" "$addr" "$@" "$conf" ||
    { echo "--- asterisk log"; tail -n 60 "$tmp/log/console.log"; exit 1; }
}

run "UDP, audio in clear" 110 15060 udp 0 -
run "TCP, encryption optional, server without it" 110 15060 tcp 1 -
echo "== asking a colleague before a transfer"
"$WORK/host/transfer" "$addr" "$conf" "$tmp/transfer.wav" ||
  { echo "--- asterisk log"; tail -n 80 "$tmp/log/console.log"; exit 1; }
# From here on the server records every SIP message, to prove none travels in clear.
asterisk -C "$conf" -rx 'pjsip set logger on' >/dev/null
run "TLS with checked certificate, encrypted audio required" 111 15061 tls 2 "$tmp/keys/server.pem"
run "TLS, encryption optional, server requires it" 111 15061 tls 1 "$tmp/keys/server.pem"
watch "who is free, over TLS" 15061 tls "$tmp/keys/server.pem"

grep -a -q 'from TLS:' "$tmp/log/sip.log" || { echo "FAIL: no SIP log" >&2; exit 1; }
if grep -a -E 'Received SIP (request|response).* from (UDP|TCP):' "$tmp/log/sip.log"; then
  echo "FAIL: something was sent without encryption" >&2
  exit 1
fi
echo "ok: with TLS selected, nothing was sent in clear"

# A stand-in for the Bark server: writes down every alert.
alerts="$tmp/alerts"
touch "$alerts"
python3 -u - "$alerts" >"$tmp/alerts.port" <<'PY' &
import http.server, sys, urllib.parse

class Alerts(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        body = self.rfile.read(int(self.headers["Content-Length"])).decode()
        fields = dict(urllib.parse.parse_qsl(body))
        fields.pop("id", None)
        with open(sys.argv[1], "a") as out:
            print(self.path, *(f"{k}={fields[k]}" for k in sorted(fields)), sep="|", file=out)
        self.send_response(200)
        self.end_headers()

    def log_message(self, *args):
        pass

server = http.server.HTTPServer(("127.0.0.1", 0), Alerts)
print(server.server_port)
server.serve_forever()
PY
alerts_pid=$!
for _ in $(seq 50); do [ -s "$tmp/alerts.port" ] && break; sleep 0.1; done
asterisk -C "$conf" -rx "database put meower-push 110 http://127.0.0.1:$(cat "$tmp/alerts.port")/KEY" >/dev/null

"$WORK/host/features" "$addr" "$conf" "$tmp/features.wav" ||
  { echo "--- asterisk log"; tail -n 60 "$tmp/log/console.log"; exit 1; }
ring='/KEY|body=Tap to answer|call=1|group=Meower|level=timeSensitive|title=Ann, "the" Baker & Co; 100%|url=meower://wake'
[ "$(cat "$alerts")" = "$ring" ] || { echo "FAIL: unexpected alerts:" >&2; cat "$alerts" >&2; exit 1; }
echo "ok: the closed app got exactly one alert"
if compgen -G "$tmp/spool/tmp/meower-reason-*" >/dev/null; then
  echo "FAIL: a recorded reason was left behind" >&2
  exit 1
fi
echo "ok: recorded reasons are deleted"
# Two messages were left: after pressing 2, and before picking up.
[ "$(ls "$tmp"/spool/voicemail/default/110/INBOX/msg*.txt | wc -l)" = 3 ] ||
  { echo "FAIL: unexpected voicemails:" >&2; ls "$tmp"/spool/voicemail/default/110/INBOX >&2; exit 1; }
echo "ok: what was said before picking up is kept as a voicemail"
if asterisk -C "$conf" -rx 'database show meower-call' | grep -q /meower-call/; then
  echo "FAIL: call notes were left behind" >&2
  exit 1
fi
echo "ok: nothing is left in the database"

# Nobody opens the app, and the caller gives up.
: >"$alerts"
asterisk -C "$conf" -rx 'channel originate Local/closed@callers application Echo' >/dev/null 2>&1 &
sleep 3
asterisk -C "$conf" -rx 'channel request hangup all' >/dev/null
sleep 2
grep -q 'body=Missed call|group=Meower|title=Ann, ' "$alerts" ||
  { echo "FAIL: no missed call alert:" >&2; cat "$alerts" >&2; exit 1; }
echo "ok: a missed call replaces the alert"

: >"$alerts"
asterisk -C "$conf" -rx 'channel originate Local/live@callers application Wait 6' >/dev/null 2>&1 &
sleep 9
expected='/KEY|body=Leaving a voicemail now|call=1|group=Meower|level=timeSensitive|title=Ann, "the" Baker & Co; 100%|url=meower://wake'
[ "$(cat "$alerts")" = "$expected" ] || { echo "FAIL: unexpected alerts:" >&2; cat "$alerts" >&2; exit 1; }
echo "ok: live voicemail alerts a closed app, without a missed call after it"

echo "== the voicemail list changes a real mailbox"
# Stands in for FreePBX: the same send_request its manager connection offers.
cat >"$tmp/freepbx.conf" <<'PHP'
<?php
$astman = new class {
    private $socket;
    public function __construct() {
        $this->socket = fsockopen('127.0.0.1', 15038);
        fgets($this->socket);
        $this->send_request('Login', ['Username' => 'test', 'Secret' => 'test', 'Events' => 'off']);
    }
    public function send_request($action, $parameters) {
        $text = "Action: $action\r\n";
        foreach ($parameters as $name => $value) {
            $text .= "$name: $value\r\n";
        }
        fwrite($this->socket, "$text\r\n");
        $reply = [];
        while (($line = fgets($this->socket)) !== false) {
            if (rtrim($line) === '') {
                if (isset($reply['Response'])) {
                    break;
                }
                $reply = [];
                continue;
            }
            [$name, $value] = array_pad(explode(': ', rtrim($line), 2), 2, '');
            $reply[$name] = $value;
        }
        return $reply;
    }
};
PHP
key=$(openssl rand -hex 24)
echo "110:$key" >"$tmp/voicemail.keys"
MEOWER_VOICEMAIL_KEYS="$tmp/voicemail.keys" MEOWER_VOICEMAIL_DIR="$tmp/spool/voicemail/default" \
  FREEPBX_CONF="$tmp/freepbx.conf" php -S 127.0.0.1:15080 -t "$here/../../companion" >"$tmp/php.log" 2>&1 &
php_pid=$!
url="http://127.0.0.1:15080/meower-voicemail.php?box=110"
for _ in $(seq 50); do curl -s -o /dev/null "$url" && break; sleep 0.1; done
api() { curl -sS --fail-with-body -H "X-Meower-Token: $key" "$@"; }
# count <folder>: how many messages the list shows in it
count() { api "$url" | python3 -c 'import json,sys; print(sum(m["folder"] == sys.argv[1] for m in json.load(sys.stdin)["messages"]))' "$1"; }
newest() { api "$url" | python3 -c 'import json,sys; print([m for m in json.load(sys.stdin)["messages"] if m["folder"] == "INBOX"][0]["id"])'; }
mwi() { asterisk -C "$conf" -rx 'voicemail show users' | awk '$2 == "110" { print $NF }'; }

[ "$(count INBOX) $(count Old) $(mwi)" = "3 0 3" ] || { echo "FAIL: unexpected start: $(api "$url")" >&2; exit 1; }
id=$(newest)
api -o "$tmp/recording.wav" "$url&folder=INBOX&audio=$id"
[ "$(head -c 4 "$tmp/recording.wav")" = RIFF ] || { echo "FAIL: no recording" >&2; exit 1; }
echo "ok: a real recording can be played"
api -d action=heard -d folder=INBOX -d "id=$id" "$url" >/dev/null
[ "$(count INBOX) $(count Old) $(mwi)" = "2 1 2" ] || { echo "FAIL: not marked heard: $(api "$url")" >&2; exit 1; }
echo "ok: heard messages leave the new ones"
api -d action=delete -d folder=Old -d "id=$id" "$url" >/dev/null
api -d action=delete -d folder=INBOX -d "id=$(newest)" "$url" >/dev/null
[ "$(count INBOX) $(count Old) $(mwi)" = "1 0 1" ] || { echo "FAIL: not deleted: $(api "$url")" >&2; exit 1; }
[ "$(cd "$tmp/spool/voicemail/default/110/INBOX" && echo msg*.txt)" = msg0000.txt ] ||
  { echo "FAIL: numbering has a gap:" >&2; ls "$tmp/spool/voicemail/default/110/INBOX" >&2; exit 1; }
echo "ok: deleting keeps the mailbox in order"

echo "== a certificate from someone else must be refused"
"$WORK/host/calltest-badcert" "$addr" 15061 "$tmp/keys/other.pem"
echo "all call tests passed"
