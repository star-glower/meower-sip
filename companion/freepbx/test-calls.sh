#!/usr/bin/env bash
# Real calls through a real FreePBX, with the features switched on by the module.
# For a TEST server only. Run as root on it, with the module installed, extension 110 with
# voicemail, UDP switched on, and the engine built (engine/build.sh host).
#   test-calls.sh <server address> [port] [ask|live|closed]
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
engine="$here/../../engine"
work=${MEOWER_ENGINE_WORK:-$engine/build}
prefix="$work/host/prefix"
server=$1 port=${2:-5060} only=${3:-}
tmp=$(mktemp -d)
bark=
finish() {
  [ -z "$bark" ] || kill "$bark" 2>/dev/null || true
  php "$tmp/switch.php" alerts 110 0 >/dev/null || true
  php "$tmp/switch.php" live 110 0 >/dev/null || true
  fwconsole reload >/dev/null || true
  rm -rf "$tmp"
}

cc -std=c11 -Wall -Wextra -Werror -D_GNU_SOURCE "$here/test-calls.c" -o "$tmp/test-calls" \
  -I"$prefix/include" -I"$prefix/include/re" -I"$engine/include" \
  "$prefix"/lib/lib{meowerbridge,baresip,re,ssl,crypto,opus,g722}.a -lz -lpthread -ldl -lm -lresolv

cat >"$tmp/switch.php" <<'PHP'
<?php
$bootstrap_settings['freepbx_auth'] = false;
include '/etc/freepbx.conf';
if ($argv[1] === 'secret') {
    echo \FreePBX::Core()->getDevice($argv[2])['secret'];
    exit;
}
$_REQUEST['command'] = $argv[1];
$_POST['data'] = json_encode(['ext' => $argv[2], 'on' => $argv[3] === '1', 'url' => 'http://127.0.0.1:8099/TestKey123']);
$answer = \FreePBX::Meowersip()->ajaxHandler();
if (!$answer['ok']) {
    fwrite(STDERR, $answer['error'] . "\n");
    exit(1);
}
PHP
trap finish EXIT
secret=$(php "$tmp/switch.php" secret 110)
calls() { "$tmp/test-calls" "$server" "$port" "$secret" "$tmp/rx.wav" "$1"; }

wanted() { [ -z "$only" ] || [ "$only" = "$1" ]; }

if wanted ask; then
echo "== Ask reason"
calls ask
fi

if wanted live; then
echo "== Live Voicemail"
php "$tmp/switch.php" live 110 1
fwconsole reload >/dev/null
calls live
php "$tmp/switch.php" live 110 0
fi

if wanted closed; then
echo "== Ringing when closed"
cat >"$tmp/bark.py" <<'PY'
import http.server, sys
class Bark(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        body = self.rfile.read(int(self.headers["Content-Length"])).decode()
        open(sys.argv[1], "a").write(self.path + " " + body + "\n")
        self.send_response(200); self.end_headers(); self.wfile.write(b"{}")
    def log_message(self, *args): pass
http.server.HTTPServer(("127.0.0.1", 8099), Bark).serve_forever()
PY
python3 "$tmp/bark.py" "$tmp/alerts" &
bark=$!
php "$tmp/switch.php" alerts 110 1
fwconsole reload >/dev/null
calls closed
grep -q '^/TestKey123 .*call=1' "$tmp/alerts" || { echo "no alert was sent" >&2; exit 1; }
echo "ok: an alert was sent"
fi
echo "calls through FreePBX: ok"
