#!/usr/bin/env bash
# Starts a headless phone emulator on a GitHub runner.
set -euo pipefail
API="${API:-36}"
SDK="$ANDROID_HOME"
ADB="$SDK/platform-tools/adb"
MANAGER="$(ls -d "$SDK"/cmdline-tools/*/bin | sort -V | tail -1)"
# avdmanager and the emulator look in different places unless both are told.
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p "$ANDROID_AVD_HOME"

# Newer versions come with a minor number, such as android-37.2.
LIST="$("$MANAGER/sdkmanager" --list 2> /dev/null | grep -oE "system-images;android-$API(\.[0-9]+)?;google_apis;x86_64" | sort -uV)"
echo "$LIST"
IMAGE="$(tail -1 <<< "$LIST")"
test -n "$IMAGE"
echo "Using $IMAGE"
"$MANAGER/sdkmanager" --install "$IMAGE" emulator platform-tools > /dev/null
echo no | "$MANAGER/avdmanager" create avd --force -n strictlock -k "$IMAGE" -d pixel_7 > /dev/null
# The default storage is too small to install anything on the newest images.
sed -i '/^disk.dataPartition.size/d' "$ANDROID_AVD_HOME/strictlock.avd/config.ini"
echo "disk.dataPartition.size=8G" >> "$ANDROID_AVD_HOME/strictlock.avd/config.ini"
# The Android 17 image stops with a graphics error unless direct memory is off.
EXTRA=()
if [ "${API%%.*}" -ge 37 ]; then EXTRA=(-feature -GLDirectMem,-HasSharedSlotsHostMemoryAllocator); fi
nohup "$SDK/emulator/emulator" -avd strictlock -no-window -gpu swiftshader_indirect -noaudio -no-boot-anim \
  -no-snapshot -camera-back none -camera-front none -memory 6144 -cores 4 "${EXTRA[@]}" > /tmp/emulator.log 2>&1 &
PID=$!
for _ in $(seq 150); do
  if ! kill -0 "$PID" 2> /dev/null; then
    echo "::error::The emulator stopped"
    cat /tmp/emulator.log
    exit 1
  fi
  if [ "$("$ADB" shell getprop sys.boot_completed 2> /dev/null | tr -d '\r')" = 1 ]; then
    "$ADB" shell getprop ro.build.fingerprint
    exit 0
  fi
  sleep 2
done
echo "::error::The emulator did not finish starting"
tail -50 /tmp/emulator.log
exit 1
