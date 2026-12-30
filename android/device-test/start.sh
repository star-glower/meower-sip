#!/usr/bin/env bash
# Starts an emulated device on a GitHub runner and waits until it is ready.
#   start.sh <phone|tablet> <system image>
set -euo pipefail

kind=$1 image=$2
if [ "$kind" = phone ]; then
  sudo apt-get update -q
  sudo apt-get install -qy --no-install-recommends asterisk asterisk-modules
  # The test brings its own configuration.
  sudo systemctl stop asterisk || true
  sudo chmod -R a+rwX /var/lib/asterisk
fi
[ ! -e /dev/kvm ] || sudo chmod a+rw /dev/kvm
tools="$ANDROID_HOME/cmdline-tools/latest/bin"
adb="$ANDROID_HOME/platform-tools/adb"
emulator="$ANDROID_HOME/emulator/emulator"
log=$PWD/emulator.log
# Otherwise the two tools may look in different places.
export ANDROID_AVD_HOME="${RUNNER_TEMP:-/tmp}/avd"
mkdir -p "$ANDROID_AVD_HOME"
(yes || true) | "$tools/sdkmanager" emulator platform-tools "$image" > sdk.log 2>&1 || { tail -c 1000 sdk.log; exit 1; }
echo no | "$tools/avdmanager" create avd -f -n test -k "$image" > sdk.log 2>&1 || { tail -c 1000 sdk.log; exit 1; }

if [ "$kind" = phone ]; then size="1080 2400 420 portrait"; else size="1600 2560 320 portrait"; fi
read -r width height density orientation <<< "$size"
config="$ANDROID_AVD_HOME/test.avd/config.ini"
sed -i -E '/^(hw\.lcd\.(width|height|density)|hw\.mainKeys|hw\.keyboard|hw\.initialOrientation|vm\.heapSize|hw\.ramSize|hw\.cpu\.ncore)=/d' "$config"
cat >> "$config" <<INI
hw.lcd.width=$width
hw.lcd.height=$height
hw.lcd.density=$density
hw.initialOrientation=$orientation
hw.mainKeys=no
hw.keyboard=yes
hw.ramSize=4096
hw.cpu.ncore=4
vm.heapSize=512
INI
"$emulator" -accel-check || true
nohup "$emulator" -avd test -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics \
  -gpu swiftshader_indirect ${EMULATOR_OPTIONS:-} > "$log" 2>&1 < /dev/null &
pid=$!
for _ in $(seq "${BOOT_TRIES:-120}"); do
  if [ "$("$adb" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; then
    "$adb" devices
    sleep 10
    exit 0
  fi
  kill -0 $pid 2>/dev/null || { echo "error: the emulator stopped"; break; }
  sleep 2
done
echo "error: the device did not start"
"$adb" devices
grep -aiE 'error|fatal|fail' "$log" | cut -c 1-300 | tail -n 15 | sed 's/^/error: /' || true
tail -n 12 "$log" | cut -c 1-300
exit 1
