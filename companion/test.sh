#!/usr/bin/env bash
# Runs the directory script against a stand-in for FreePBX. Needs php and curl.
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
tmp=$(mktemp -d)
pid=
trap '[ -z "$pid" ] || kill "$pid" 2>/dev/null || true; rm -rf "$tmp"' EXIT

cat >"$tmp/freepbx.conf" <<'PHP'
<?php
echo "a stray warning from FreePBX";
class FreePBX {
    public static function Core() { return new self(); }
    public function getAllUsers() {
        return ['110' => ['extension' => '110', 'name' => 'Anna Müller', 'voicemail' => 'default'],
                '007' => ['extension' => '007', 'name' => null]];
    }
}
PHP
key=0123456789abcdef0123456789abcdef
echo "$key" >"$tmp/key"

port=$((20000 + RANDOM % 20000))
MEOWER_KEY_FILE="$tmp/key" FREEPBX_CONF="$tmp/freepbx.conf" \
  php -S "127.0.0.1:$port" -t "$here" >"$tmp/php.log" 2>&1 &
pid=$!
url="http://127.0.0.1:$port/meower-directory.php"
for _ in $(seq 50); do
  curl -s -o /dev/null "$url" && break
  sleep 0.1
done

# expect <status> <curl arguments...>
expect() {
  local want=$1 got
  shift
  got=$(curl -s -o "$tmp/body" -w '%{http_code}' "$@" "$url")
  [ "$got" = "$want" ] || { echo "expected $want, got $got: $(cat "$tmp/body")" >&2; exit 1; }
}

expect 401
expect 401 -H "X-Meower-Token: wrong"
expect 405 -X POST -H "X-Meower-Token: $key"
expect 200 -H "X-Meower-Token: $key"
want='{"version":1,"users":[{"extension":"110","name":"Anna Müller"},{"extension":"007","name":""}]}'
[ "$(cat "$tmp/body")" = "$want" ] || { echo "unexpected answer: $(cat "$tmp/body")" >&2; exit 1; }
echo short >"$tmp/key"
expect 503 -H "X-Meower-Token: short"
echo "directory script: ok"
