#!/usr/bin/env bash
# Starts an emulated device on a GitHub runner and waits until it is ready.
#   start.sh <phone|tablet> <system image> <device>
set -euo pipefail

kind=$1 image=$2 device=$3
if [ "$kind" = phone ]; then
  sudo apt-get update -q
  sudo apt-get install -qy --no-install-recommends asterisk asterisk-modules
  # The test brings its own configuration.
  sudo systemctl stop asterisk || true
  sudo chmod -R a+rwX /var/lib/asterisk
fi
sudo chmod a+rw /dev/kvm
tools="$ANDROID_HOME/cmdline-tools/latest/bin"
adb="$ANDROID_HOME/platform-tools/adb"
(yes || true) | "$tools/sdkmanager" emulator platform-tools "$image" | tail -n 3
echo no | "$tools/avdmanager" create avd -n test -k "$image" -d "$device"
nohup "$ANDROID_HOME/emulator/emulator" -avd test -no-window -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect -memory 4096 -cores 3 > emulator.log 2>&1 &
for _ in $(seq 150); do
  [ "$("$adb" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" != 1 ] || { sleep 10; exit 0; }
  sleep 2
done
echo "error: the device did not start"
tail -n 20 emulator.log
exit 1
