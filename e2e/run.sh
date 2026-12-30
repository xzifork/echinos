#!/usr/bin/env bash
# run.sh IMAGE PART APKS OUT: starts an emulator with the system image IMAGE ("android-30;google_apis") and runs one part
# of the end-to-end tests on it, "use" or "move" (below), with the release APKs standard.apk and no-google-play.apk in
# the directory APKS. Screenshots and logs go to OUT. Run by .github/workflows/end-to-end.yml.
set -euo pipefail

IMAGE="system-images;$1;x86_64"
PART="$2"
APKS="$3"
OUT="$(mkdir -p "$4" && cd "$4" && pwd)"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK="$(mktemp -d)"
PHOTOS="$WORK/photos"
APP=io.github.xzifork.echinos
PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$WORK/maestro/bin:$PATH"
export MAESTRO_CLI_NO_ANALYTICS=1 ANDROID_AVD_HOME="$WORK/avd"

say() { echo "$(date +%T) $*"; }

finish() {
  STATUS=$?
  if [ "$STATUS" -ne 0 ]; then
    adb exec-out screencap -p > "$OUT/failed.png" || true
    adb shell uiautomator dump /sdcard/window.xml > /dev/null 2>&1 && adb pull /sdcard/window.xml "$OUT/failed.xml" > /dev/null || true
  fi
  adb logcat -d > "$OUT/logcat.txt" || true
  say "end ($STATUS)"
}

start_emulator() {
  yes | sdkmanager --licenses > /dev/null || true
  sdkmanager platform-tools emulator "$IMAGE" > /dev/null
  mkdir -p "$ANDROID_AVD_HOME"
  echo no | avdmanager create avd -n e2e -d pixel_6 -k "$IMAGE" > /dev/null
  emulator -avd e2e -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 4096 -cores 4 \
    > "$OUT/emulator.txt" 2>&1 &
  trap finish EXIT
  timeout 300 adb wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ] || [ ! -d /sdcard/Pictures ]; do sleep 1; done'
  # The app needs no internet; without it Google's apps do not update themselves during the tests.
  [ "$PART" = scan ] || adb shell cmd connectivity airplane-mode enable
  say "emulator started"
}

install_maestro() {
  curl -fsSL -o "$WORK/maestro.zip" https://github.com/mobile-dev-inc/maestro/releases/download/cli-2.14.0/maestro.zip
  echo "8ec4d45b57d8fe1cabac5063fba93fe8badd1b0768a01918be2c192b28b96500  $WORK/maestro.zip" | sha256sum -c -
  unzip -q "$WORK/maestro.zip" -d "$WORK"
}

# flow NAME [KEY=VALUE…]: runs flows/NAME.yaml, on $APP unless it says APP=….
flow() {
  local NAME="$1" ARGS=(-e "APP=$APP") VALUE
  shift
  for VALUE in "$@"; do ARGS+=(-e "$VALUE"); done
  say "flow $NAME $*"
  maestro test "${ARGS[@]}" --test-output-dir "$OUT/$NAME" "$HERE/flows/$NAME.yaml"
}

# Also over an installed version, whose data stays.
install() {
  say "install $1"
  for _ in 1 2 3; do adb install -r "$1" && return; sleep 5; done
  return 1
}

# add_photo NAME…: puts these made-up receipts among the phone's photos.
add_photo() {
  local NAME
  for NAME in "$@"; do adb push "$PHOTOS/$NAME.jpg" /sdcard/Pictures/; done
  adb shell content call --method scan_volume --uri content://media --arg external_primary > /dev/null
}

# What the user does with the app.
use() {
  install "$APKS/$BUILD.apk"
  flow add
  if [ "$READS" = yes ]; then flow read; fi
  flow type
  flow screens
  flow share
  adb shell cat "/sdcard/Pictures/Echinos/*" > "$WORK/saved.jpg"
  cmp "$WORK/saved.jpg" "$PHOTOS/hardware.jpg" || cmp "$WORK/saved.jpg" "$PHOTOS/bakery.jpg" || cmp "$WORK/saved.jpg" "$PHOTOS/florist.jpg"
  flow draft
  adb shell am kill "$APP"
  if adb shell pidof "$APP"; then echo "::error::Android did not end the process"; return 1; fi
  flow draft-back
  add_photo long
  flow long "READS=$READS"
}

# The receipts move: from Receipt Vault, into an empty app, over an uninstall and through updates.
move() {
  local OLD=com.receiptvault.app OLD_APK=ReceiptVault-0.3.0.apk
  if [ "$BUILD" = no-google-play ]; then OLD_APK=ReceiptVault-0.3.0-no-google-play.apk; fi
  gh release download v0.3.0 -p "$OLD_APK" -O "$WORK/receipt-vault.apk"
  install "$WORK/receipt-vault.apk"
  flow add APP=$OLD
  flow type APP=$OLD
  flow export APP=$OLD
  adb uninstall "$OLD"

  install "$APKS/$BUILD.apk"
  flow import 'FILE=receipt-vault-backup-.*'
  flow check STEP=receipt-vault
  flow export
  adb shell pm clear "$APP"
  flow import 'FILE=echinos-backup-.*'
  flow check STEP=import

  adb shell am start -a android.intent.action.DELETE -d "package:$APP"
  flow uninstall
  if adb shell pm path "$APP"; then echo "::error::The app is still installed"; return 1; fi
  install "$APKS/standard.apk"
  flow check STEP=standard
  if [ "$READS" = yes ]; then
    install "$APKS/no-google-play.apk"
    flow check STEP=no-google-play
  fi
}

scan() {
  install "$APKS/standard.apk"
  flow scan || true
  for i in $(seq 1 3); do
    adb exec-out screencap -p > "$OUT/scan-$i.png"; adb shell uiautomator dump /sdcard/w.xml > /dev/null 2>&1; adb pull /sdcard/w.xml "$OUT/scan-$i.xml" > /dev/null 2>&1 || true
    sleep 5
  done
  flow add
  flow read
}

# Android 11's emulator cannot run the ARM code of text recognition (its translation aborts), so there the standard build
# is used, whose text recognition its Google Play services are too old for.
if [ "$1" = "android-30;google_apis" ]; then BUILD=standard READS=no; else BUILD=no-google-play READS=yes; fi

say "start"
start_emulator
install_maestro
python3 "$HERE/receipts.py" "$PHOTOS"
add_photo hardware bakery florist
"$PART"
