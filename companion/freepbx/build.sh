#!/usr/bin/env bash
# Packs the FreePBX module: meowersip/ plus the dialplan and web scripts from companion/.
# build.sh <folder for meowersip.tgz>
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
out=$(mkdir -p "$1" && cd "$1" && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

cp -r "$here/meowersip" "$tmp/"
module="$tmp/meowersip"
mkdir "$module/dialplan" "$module/web"
cp "$here/../wake/meower-wake.conf" "$here/../live-voicemail/meower-live.conf" \
  "$here/../screening/meower-screen.conf" "$module/dialplan/"
cp "$here/../meower-directory.php" "$here/../meower-voicemail.php" "$module/web/"
cp "$here/../LICENSE" "$module/"
tar -C "$tmp" --owner=0 --group=0 --sort=name -czf "$out/meowersip.tgz" meowersip
echo "built $out/meowersip.tgz"
