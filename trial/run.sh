#!/usr/bin/env bash
# run.sh IMAGE APK OUT
set -euo pipefail
IMAGE="$1" APK="$2"; mkdir -p "$3"; OUT="$(cd "$3" && pwd)"
HERE="$(cd "$(dirname "$0")" && pwd)"; WORK="$(mktemp -d)"; APP=io.github.xzifork.echinos.debug
V=2.14.0 SHA=8ec4d45b57d8fe1cabac5063fba93fe8badd1b0768a01918be2c192b28b96500
PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$WORK/maestro/bin:$PATH"
export MAESTRO_CLI_NO_ANALYTICS=1 ANDROID_AVD_HOME="$WORK/avd"
say() { echo "=== $(date +%T) $*"; }
finish() { S=$?; [ $S = 0 ] || timeout 30 adb exec-out screencap -p > "$OUT/failed.png" || true; timeout 60 adb logcat -d > "$OUT/logcat.txt" || true; say "end ($S)"; }
flow() { local N=$1 A=(-e "APP=$APP") X; shift; for X in "$@"; do A+=(-e "$X"); done; say "flow $N $*"; timeout 600 maestro test "${A[@]}" --test-output-dir "$OUT/$N" "$HERE/flows/$N.yaml"; }
app() { "$HERE/mail/build.sh" "$1" "$2" "$WORK/$1.apk"; adb install -r "$WORK/$1.apk"; }
top() { adb shell dumpsys activity activities | grep -E "topResumedActivity|ResumedActivity" | head -2; }
# check NAME FOLDER: what the mail app got
check() {
  rm -rf "$WORK/got"; adb pull "/sdcard/Android/data/com.example.$1/files/$2" "$WORK/got" > /dev/null
  cp -r "$WORK/got" "$OUT/$1-$2-$(date +%s)"
  cat "$WORK/got/mail.txt"
  for P in 1 2; do sha256sum "$WORK"/got/*-page-$P-of-2.jpg; done; sha256sum "$WORK"/photos/*.jpg
  for F in "$WORK"/photos/*.jpg; do cat "$WORK"/got/*.jpg > /dev/null; sha256sum "$WORK"/got/*.jpg | grep -q "$(sha256sum < "$F" | cut -d' ' -f1)" || { echo "PICTURE DIFFERS $F"; return 1; }; done
  grep -q '^to: \[echinos@agentmail.to\]$' "$WORK/got/mail.txt"; grep -q '^subject: Misread receipt, Echinos Debug ' "$WORK/got/mail.txt"
  ! grep -E "ERROR|WRITABLE" "$WORK/got/mail.txt"
  echo "--- text file"; cat "$WORK"/got/*.txt | tail -n +1 | grep -v "^file:" | head -90; grep -q "^#V app" "$WORK"/got/receipt-*.txt
}

yes | sdkmanager --licenses > /dev/null || true
sdkmanager platform-tools emulator "platforms;android-37.2" "build-tools;37.0.0" "system-images;$IMAGE;x86_64" > /dev/null
mkdir -p "$ANDROID_AVD_HOME"; echo no | avdmanager create avd -n e -d pixel_6 -k "system-images;$IMAGE;x86_64" > /dev/null
adb start-server
emulator -avd e -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 4096 -cores 4 > "$OUT/emulator.txt" 2>&1 &
trap finish EXIT
timeout 300 adb wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ] || [ ! -d /sdcard/Pictures ]; do sleep 1; done'
adb root || true; sleep 5; adb wait-for-device
adb shell cmd connectivity airplane-mode enable || true
curl -fsSL --retry 3 -o "$WORK/m.zip" "https://github.com/mobile-dev-inc/maestro/releases/download/cli-$V/maestro.zip"
echo "$SHA  $WORK/m.zip" | sha256sum -c -; unzip -q "$WORK/m.zip" -d "$WORK"
python3 "$HERE/receipts.py" "$WORK/photos"; adb push "$WORK"/photos/*.jpg /sdcard/Pictures/
adb shell content call --method scan_volume --uri content://media --arg external_primary > /dev/null

say "apps for mailto and for SEND_MULTIPLE */* on this image"
adb shell cmd package query-activities --brief -a android.intent.action.SENDTO -d mailto: || true
adb shell cmd package query-activities --brief -a android.intent.action.SEND_MULTIPLE -t "'*/*'" || true
adb install "$APK"
app files files; app address address
GMAIL=com.google.android.gm; HAS_GMAIL=no
if adb shell pm path $GMAIL; then HAS_GMAIL=yes; adb shell pm disable-user --user 0 $GMAIL; fi

flow add
flow correct "NAME=Shop A"
flow none
app one mail
say "the old way: type and mailto selector in one intent"
adb shell "am start -a android.intent.action.SEND_MULTIPLE -t '*/*' --selector -a android.intent.action.SENDTO -d mailto:" 2>&1 | tail -3 || true
say "the old way without the type"
adb shell "am start -a android.intent.action.SEND_MULTIPLE --selector -a android.intent.action.SENDTO -d mailto:" 2>&1 | tail -3 || true
top; adb shell am force-stop com.example.one; flow back NAME=before-one

say "ONE MAIL APP"
flow open NAME=one-mail; top; check one first
say "Echinos no longer runs, the mail app reads the files again"
adb shell am kill "$APP"; sleep 2; adb shell pidof "$APP" || echo "Echinos is not running"
flow again; check one again
flow back NAME=one-back
adb exec-out uiautomator dump /dev/tty | grep -c "Report mistake" && { echo "LINE STILL THERE"; exit 1; } || true

say "SEVERAL"
app two mail; app three mail; app four mail
if [ $HAS_GMAIL = yes ]; then adb shell pm enable $GMAIL; fi
flow correct "NAME=Shop B"
flow list; check two first

if [ $HAS_GMAIL = yes ]; then
  say "GMAIL ALONE"
  for N in one two three four; do adb uninstall com.example.$N; done
  flow correct "NAME=Shop C"
  flow open NAME=gmail; top; sleep 5; adb exec-out screencap -p > "$OUT/gmail-later.png"
fi
say "ALL DONE"
