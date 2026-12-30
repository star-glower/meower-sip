#!/usr/bin/env bash
# macOS only. Opens the demo on a simulated iPad and iPhone and photographs its screens.
#   scripts/ios_screenshots.sh <MeowerSIP.app> <output folder>
set -euo pipefail

app=$1 out=$2
bundle=$(/usr/libexec/PlistBuddy -c 'Print CFBundleIdentifier' "$app/Info.plist")
mkdir -p "$out"

shoot() {
  local device=$1 name=$2
  shift 2
  xcrun simctl terminate "$device" "$bundle" >/dev/null 2>&1 || true
  xcrun simctl launch "$device" "$bundle" "$@" >/dev/null
  sleep 7
  xcrun simctl io "$device" screenshot "$out/$name.png" >/dev/null 2>&1
  echo "$name"
}

on() {
  local short=$1 pattern=$2 device
  device=$(xcrun simctl list devices available | grep -E "$pattern" | head -n 1 | grep -oE '[0-9A-F-]{36}')
  xcrun simctl boot "$device"
  xcrun simctl bootstatus "$device" -b >/dev/null
  xcrun simctl install "$device" "$app"
  xcrun simctl privacy "$device" grant microphone "$bundle" || true
  shoot "$device" "$short-setup"
  for tab in calls people voicemail settings; do
    shoot "$device" "$short-$tab" -demo YES -tab "$tab"
  done
  if [ "$short" = iphone ]; then shoot "$device" "$short-keypad" -demo YES -tab keypad; fi
  shoot "$device" "$short-incoming" -demo YES -call incoming
  shoot "$device" "$short-call" -demo YES -call outgoing -language de
  xcrun simctl shutdown "$device"
}

on ipad 'iPad (Pro|Air) 1[13]'
on iphone 'iPhone 1[678]'
