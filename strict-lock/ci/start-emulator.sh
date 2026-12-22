#!/usr/bin/env bash
# Starts a headless phone emulator on a GitHub runner.
set -euo pipefail
API="${API:-36}"
IMAGE="system-images;android-$API;google_apis;x86_64"
SDK="$ANDROID_HOME"
MANAGER="$(ls -d "$SDK"/cmdline-tools/*/bin | sort -V | tail -1)"

yes 2>/dev/null | "$MANAGER/sdkmanager" --licenses > /dev/null || true
"$MANAGER/sdkmanager" --install "$IMAGE" emulator platform-tools > /dev/null
echo no | "$MANAGER/avdmanager" create avd --force -n strictlock -k "$IMAGE" -d pixel_7
nohup "$SDK/emulator/emulator" -avd strictlock -no-window -gpu swiftshader_indirect -noaudio -no-boot-anim \
  -no-snapshot -camera-back none -memory 4096 > /tmp/emulator.log 2>&1 &
timeout 420 "$SDK/platform-tools/adb" wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 1; done'
"$SDK/platform-tools/adb" shell getprop ro.build.fingerprint
