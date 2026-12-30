#!/usr/bin/env bash
# The voicemail script against a made-up mailbox and a stand-in for Asterisk. Needs php and curl.
# engine/test/run.sh repeats the changing parts against a real Asterisk.
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
tmp=$(mktemp -d)
pid=
trap '[ -z "$pid" ] || kill "$pid" 2>/dev/null || true; rm -rf "$tmp"' EXIT

mkdir -p "$tmp/default/110/INBOX" "$tmp/default/110/Old" "$tmp/default/111/INBOX"
# message <box/folder/number> <id> <callerid> <origtime>
message() {
  printf '[message]\ncallerid=%s\norigtime=%s\nmsg_id=%s\nduration=7\n' "$3" "$4" "$2" >"$tmp/default/$1.txt"
  printf 'sound of %s' "$2" >"$tmp/default/$1.wav"
}
message 110/INBOX/msg0000 1700000000-00000001 '"Ion Rusu" <111>' 1700000000
message 110/Old/msg0000 1600000000-00000002 '+4930123456' 1600000000
message 111/INBOX/msg0000 1700000000-00000003 '"Secret" <112>' 1700000000

cat >"$tmp/freepbx.conf" <<PHP
<?php
echo "a stray warning from FreePBX";
\$astman = new class {
    public function send_request(\$action, \$parameters) {
        file_put_contents('$tmp/asterisk.log', \$action . ' ' . implode(' ', \$parameters) . "\n", FILE_APPEND);
        return ['Response' => 'Success'];
    }
};
PHP
a=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
b=bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb
printf '110:%s\n111:%s\n112:short\n' "$a" "$b" >"$tmp/keys"

port=$((20000 + RANDOM % 20000))
MEOWER_VOICEMAIL_KEYS="$tmp/keys" MEOWER_VOICEMAIL_DIR="$tmp/default" FREEPBX_CONF="$tmp/freepbx.conf" \
  php -S "127.0.0.1:$port" -t "$here" >"$tmp/php.log" 2>&1 &
pid=$!
url="http://127.0.0.1:$port/meower-voicemail.php"
for _ in $(seq 50); do
  curl -s -o /dev/null "$url" && break
  sleep 0.1
done

# expect <status> <query> <key> [curl arguments...]
expect() {
  local want=$1 query=$2 key=$3 got
  shift 3
  got=$(curl -s -o "$tmp/body" -w '%{http_code}' -H "X-Meower-Token: $key" "$@" "$url?$query")
  [ "$got" = "$want" ] || { echo "expected $want, got $got for $query: $(cat "$tmp/body")" >&2; exit 1; }
}
body_is() {
  [ "$(cat "$tmp/body")" = "$1" ] || { echo "unexpected answer: $(cat "$tmp/body")" >&2; exit 1; }
}

expect 200 box=110 "$a"
body_is '{"version":1,"messages":[{"id":"1700000000-00000001","folder":"INBOX","from":"111","name":"Ion Rusu","date":1700000000,"seconds":7},{"id":"1600000000-00000002","folder":"Old","from":"+4930123456","name":"","date":1600000000,"seconds":7}]}'
# A key opens its own mailbox only.
expect 401 box=111 "$a"
expect 401 box=110 "$b"
expect 401 box=110 ""
expect 401 box=112 short
expect 401 'box=../110' "$a"
expect 401 'box[]=110' "$a"

expect 200 'box=110&folder=INBOX&audio=1700000000-00000001' "$a"
body_is 'sound of 1700000000-00000001'
# Someone else's message, a made-up folder and a path are all just "no such message".
expect 404 'box=110&folder=INBOX&audio=1700000000-00000003' "$a"
expect 404 'box=110&folder=../111/INBOX&audio=1700000000-00000003' "$a"
expect 404 'box=110&folder=INBOX&audio=../../111/INBOX/msg0000' "$a"

[ ! -e "$tmp/asterisk.log" ] || { echo "reading must not change anything" >&2; exit 1; }
expect 200 box=110 "$a" -d action=heard -d folder=INBOX -d id=1700000000-00000001
body_is '{"ok":true}'
expect 200 box=110 "$a" -d action=delete -d folder=Old -d id=1600000000-00000002
expect 404 box=110 "$a" -d action=delete -d folder=INBOX -d id=1700000000-00000003
expect 400 box=110 "$a" -d action=shout -d folder=INBOX -d id=1700000000-00000001
want=$'VoicemailMove default 110 INBOX 1700000000-00000001 Old\nVoicemailRemove default 110 Old 1600000000-00000002'
[ "$(cat "$tmp/asterisk.log")" = "$want" ] || { echo "unexpected: $(cat "$tmp/asterisk.log")" >&2; exit 1; }

rm "$tmp/keys"
expect 503 box=110 "$a"
echo "voicemail script: ok"
