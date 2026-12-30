#!/usr/bin/env bash
# Runs a command. When it fails, its errors appear on the run's page, which needs no sign-in, unlike the log.
#   scripts/ci_run.sh <command> [arguments...]
set -uo pipefail
log=$(mktemp)
"$@" 2>&1 | tee "$log"
status=${PIPESTATUS[0]}
if [ "$status" != 0 ]; then
  errors=$(grep -aE '^e: |FAIL|[Ee]rror:|error: |undefined|What went wrong|Exception' "$log" | sort -u | head -n 60)
  [ -n "$errors" ] || errors=$(tail -n 30 "$log")
  # A new line is written as %0A. Long messages are cut off, so they go out in pieces.
  while IFS= read -r piece; do echo "::error::$piece"; done < <(
    echo "$errors" | cut -c 1-400 | sed 's/%/%25/g' | awk '{ text = text $0 "%0A" } NR % 8 == 0 { print text; text = "" } END { if (text) print text }'
    echo "Last lines:%0A$(tail -n 12 "$log" | cut -c 1-300 | sed 's/%/%25/g' | awk '{ printf "%s%%0A", $0 }')"
  )
fi
exit "$status"
