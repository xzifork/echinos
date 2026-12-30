#!/usr/bin/env bash
set -uo pipefail
IMAGE="system-images;$1;x86_64"; PHOTOS="$2"; OUT="$3"; mkdir -p "$OUT"
export ANDROID_AVD_HOME="$HOME/.android/avd"; mkdir -p "$ANDROID_AVD_HOME"
PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
t() { echo "$(date +%T) $*"; }
t start
yes | sdkmanager --licenses > /dev/null || true
sdkmanager platform-tools emulator "$IMAGE" > /dev/null; t image
curl -fsSL -o "$RUNNER_TEMP/maestro.zip" https://github.com/mobile-dev-inc/maestro/releases/download/cli-2.14.0/maestro.zip
sha256sum "$RUNNER_TEMP/maestro.zip"; unzip -q "$RUNNER_TEMP/maestro.zip" -d "$RUNNER_TEMP"; PATH="$RUNNER_TEMP/maestro/bin:$PATH"; maestro --version; t maestro
echo no | avdmanager create avd -n t -d pixel_6 -k "$IMAGE" > /dev/null
printf 'disk.dataPartition.size=6G\nhw.keyboard=yes\n' >> "$ANDROID_AVD_HOME/t.avd/config.ini"
emulator -avd t -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 4096 -cores 4 > "$OUT/emulator.log" 2>&1 &
timeout 600 adb wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 1; done'; t booted
adb shell getprop ro.product.cpu.abilist; adb shell getprop ro.dalvik.vm.native.bridge; adb shell getprop ro.build.version.release
adb shell dumpsys package com.google.android.gms | grep versionName | head -2
P=io.github.xzifork.echinos
for i in 1 2 3 4 5; do adb install -r apks/noGooglePlay/release/*.apk && break; sleep 5; done; t installed
adb shell pm path $P || adb install -r apks/standard/release/*.apk
adb push "$PHOTOS/." /sdcard/Pictures/ > /dev/null
adb shell content call --method scan_volume --uri content://media --arg external_primary; t pushed
snap() { adb exec-out screencap -p > "$OUT/$1.png"; adb shell uiautomator dump /sdcard/w.xml > /dev/null 2>&1; adb pull /sdcard/w.xml "$OUT/$1.xml" > /dev/null 2>&1; adb shell rm -f /sdcard/w.xml; t "$1"; }
flow() { printf 'appId: %s\n---\n%s\n' $P "$2" > "$OUT/$1.yaml"; timeout 300 maestro test --test-output-dir "$OUT/$1" "$OUT/$1.yaml"; echo "exit $?"; snap "$1"; }
flow 1-launch '- launchApp
- assertVisible: No receipts yet'
flow 2-picker '- tapOn: Photos
- waitForAnimationToEnd'
flow 3-back '- launchApp
- tapOn: More options
- tapOn: Import
- waitForAnimationToEnd'
flow 4-scan '- launchApp
- tapOn: Scan
- tapOn: Scan now'
sleep 45; snap 5-scan-later; sleep 60; snap 6-scan-later
adb logcat -d > "$OUT/logcat.txt"
t end
