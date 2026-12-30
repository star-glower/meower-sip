#!/usr/bin/env bash
# macOS only. Opens the demo on a simulated iPad and iPhone and photographs its screens.
#   scripts/ios_screenshots.sh <MeowerSIP.app> <output folder>
set -euo pipefail

app=$1 out=$2
bundle=$(/usr/libexec/PlistBuddy -c 'Print CFBundleIdentifier' "$app/Info.plist")
mkdir -p "$out"
exec > >(tee "$out/log.txt") 2>&1

# Simulators sometimes hang; give up on a step rather than on the whole run.
limit() { perl -e 'alarm shift; exec @ARGV' "$@"; }

shoot() {
  local device=$1 name=$2
  shift 2
  limit 20 xcrun simctl terminate "$device" "$bundle" >/dev/null 2>&1 || true
  limit 60 xcrun simctl launch "$device" "$bundle" "$@" || echo "launch failed: $name"
  sleep "${pause:-7}"
  limit 30 xcrun simctl io "$device" screenshot "$out/$name.png" || echo "no picture: $name"
  echo "$name"
}

on() {
  local short=$1 pattern=$2 device
  device=$(xcrun simctl list devices available | grep -E "$pattern" | head -n 1 | grep -oE '[0-9A-F-]{36}')
  echo "== $short $device"
  xcrun simctl boot "$device"
  limit 300 xcrun simctl bootstatus "$device" -b
  limit 120 xcrun simctl install "$device" "$app"
  limit 30 xcrun simctl privacy "$device" grant microphone "$bundle" || true
  # The first start after installing takes much longer, and until then the pictures show the home screen.
  pause=40 shoot "$device" "$short-setup"
  for tab in calls people voicemail settings; do
    shoot "$device" "$short-$tab" -demo YES -tab "$tab"
  done
  if [ "$short" = iphone ]; then
    shoot "$device" "$short-dark" -demo YES -tab people -appearance dark
    shoot "$device" "$short-keypad" -demo YES -tab keypad
    sleep 10; limit 30 xcrun simctl io "$device" screenshot "$out/keypad-10s.png"
    ps -Ao pid,pcpu,time,comm | grep MeowerSIP || true
    pause=15 shoot "$device" "keypad-again" -demo YES -tab keypad
    ps -Ao pid,pcpu,time,comm | grep MeowerSIP || true
    shoot "$device" "$short-about" -demo YES -tab settings -about YES
  fi
  shoot "$device" "$short-incoming" -demo YES -call incoming
  shoot "$device" "$short-call" -demo YES -call outgoing -language de
  limit 60 xcrun simctl shutdown "$device"
}

on ipad 'iPad (Pro|Air) 1[13]'
on iphone 'iPhone 1[678]'
