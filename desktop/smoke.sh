#!/usr/bin/env bash
# Starts the app on a few made-up screens and saves pictures of them.
#   desktop/smoke.sh <picture folder> [the installed program, otherwise the one just built]
set -euo pipefail

mkdir -p "$1"
out=$(cd "$1" && pwd)
app=${2:-}
if [ -z "$app" ]; then
  cd "$(dirname "$0")/build/compose/binaries/main/app"
  for app in "./Meower SIP/Meower SIP.exe" "./Meower SIP.app/Contents/MacOS/Meower SIP" "./Meower SIP/bin/Meower SIP"; do
    [ ! -e "$app" ] || break
  done
fi

shoot() {
  local file="$out/$1.png"
  shift
  [ "$(uname -o 2>/dev/null)" != Msys ] || file=$(cygpath -m "$file")
  # In turn, because each takes the picture off the screen.
  "$app" --demo "--shot=$file" "$@" 2>&1 | grep -v SKIKO | head -n 20 || true
  [ -s "$file" ] || { echo "error: no picture $file" >&2; exit 1; }
}

shoot engine --check
shoot calls --number=1
shoot people --tab=people --language=de
shoot settings --tab=settings --language=ro
shoot call-incoming --call=incoming --dark --screen
shoot call --call=outgoing --size=430x760
cat "$out/engine.png.txt"
