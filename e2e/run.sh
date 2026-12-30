#!/usr/bin/env bash
# run.sh IMAGE PART STANDARD_APK NO_GOOGLE_PLAY_APK OUT: starts an emulator with the system image IMAGE
# ("android-30;google_apis") and runs one part of the end-to-end tests on it with the two release APKs:
#
#   use   add photos, have them read, type values, open every screen, share, save to the gallery, come back after Android
#         ended the process, a very long receipt
#   move  the receipts from Receipt Vault, into an empty app, over an uninstall that keeps the data and through updates
#   scan  Google's scanner, and Google Play services reading receipts, with internet
#
# Only what the unit tests cannot show: the shrunk app, Android's own screens (pickers, share sheet, uninstall question),
# real installs and the real text recognition. Screenshots and logs go to OUT. Run by .github/workflows/end-to-end.yml.
set -euo pipefail

IMAGE="$1"
PART="$2"
STANDARD="$3"
NO_GOOGLE_PLAY="$4"
OUT="$(mkdir -p "$5" && cd "$5" && pwd)"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK="$(mktemp -d)"
PHOTOS="$WORK/photos"
APP=io.github.xzifork.echinos
MAESTRO_VERSION=2.14.0
MAESTRO_SHA256=8ec4d45b57d8fe1cabac5063fba93fe8badd1b0768a01918be2c192b28b96500
PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$WORK/maestro/bin:$PATH"
export MAESTRO_CLI_NO_ANALYTICS=1 ANDROID_AVD_HOME="$WORK/avd"

# Android 11's emulator cannot run the ARM code of the bundled text recognition (its translation aborts), and its Google
# Play services are too old to read receipts. There the standard build runs, and nothing is read.
if [[ "$IMAGE" == android-30* ]]; then
  READS=no FIRST="$STANDARD" OLD=ReceiptVault-0.3.0.apk
else
  READS=yes FIRST="$NO_GOOGLE_PLAY" OLD=ReceiptVault-0.3.0-no-google-play.apk
fi

say() { echo "$(date +%T) $*"; }

finish() {
  local STATUS=$?
  if [ "$STATUS" -ne 0 ]; then timeout 30 adb exec-out screencap -p > "$OUT/failed.png" || true; fi
  timeout 30 adb logcat -d > "$OUT/logcat.txt" || true
  say "end ($STATUS)"
}

start_emulator() {
  local PACKAGE="system-images;$IMAGE;x86_64"
  yes | sdkmanager --licenses > /dev/null || true
  sdkmanager platform-tools emulator "$PACKAGE" > /dev/null
  mkdir -p "$ANDROID_AVD_HOME"
  echo no | avdmanager create avd -n e2e -d pixel_6 -k "$PACKAGE" > /dev/null
  # Makes adb's key, which an image with Google Play must know from its start.
  adb start-server
  emulator -avd e2e -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 4096 -cores 4 \
    > "$OUT/emulator.txt" 2>&1 &
  trap finish EXIT
  timeout 300 adb wait-for-device shell \
    'while [ "$(getprop sys.boot_completed)" != 1 ] || [ ! -d /sdcard/Pictures ]; do sleep 1; done'
  # Without internet Google's apps do not update themselves during the tests; the app needs none.
  if [ "$PART" != scan ]; then adb shell cmd connectivity airplane-mode enable; fi
  say "emulator started"
}

install_maestro() {
  curl -fsSL --retry 3 -o "$WORK/maestro.zip" \
    "https://github.com/mobile-dev-inc/maestro/releases/download/cli-$MAESTRO_VERSION/maestro.zip"
  echo "$MAESTRO_SHA256  $WORK/maestro.zip" | sha256sum -c -
  unzip -q "$WORK/maestro.zip" -d "$WORK"
}

# flow NAME [KEY=VALUE…]: runs flows/NAME.yaml, on Echinos unless it says APP=….
flow() {
  local NAME="$1" ARGS=(-e "APP=$APP") VALUE
  shift
  for VALUE in "$@"; do ARGS+=(-e "$VALUE"); done
  say "flow $NAME $*"
  timeout 600 maestro test "${ARGS[@]}" --test-output-dir "$OUT/$NAME" "$HERE/flows/$NAME.yaml"
}

# Over an installed version, too, whose data stays.
install() {
  say "install $1"
  adb install -r "$1"
}

# add_photos NAME…: puts these made-up receipts among the phone's photos.
add_photos() {
  local NAME
  for NAME in "$@"; do adb push "$PHOTOS/$NAME.jpg" /sdcard/Pictures/; done
  adb shell content call --method scan_volume --uri content://media --arg external_primary > /dev/null
}

use() {
  install "$FIRST"
  flow add
  if [ "$READS" = yes ]; then flow read; fi
  flow type
  flow screens

  flow share
  # The copy in the gallery is one of the photos, byte for byte.
  adb shell ls -l "/sdcard/Pictures/Echinos/*"
  adb shell cat "/sdcard/Pictures/Echinos/*" > "$WORK/copy.jpg"
  sha256sum "$PHOTOS"/*.jpg "$WORK/copy.jpg"
  sha256sum "$PHOTOS"/*.jpg | grep "$(sha256sum < "$WORK/copy.jpg" | cut -d ' ' -f 1)"

  flow draft
  adb shell am kill "$APP"
  if adb shell pidof "$APP"; then echo "::error::Android did not end the process"; return 1; fi
  flow draft-back

  add_photos long
  flow long "READS=$READS"
  find "$OUT/long" -name 'long-*.png' -exec python3 "$HERE/shown.py" {} +
}

move() {
  local RECEIPT_VAULT=com.receiptvault.app APK
  gh release download v0.3.0 -p "$OLD" -D "$WORK"
  install "$WORK/$OLD"
  flow add "APP=$RECEIPT_VAULT"
  flow type "APP=$RECEIPT_VAULT"
  flow export "APP=$RECEIPT_VAULT"
  adb uninstall "$RECEIPT_VAULT"

  install "$FIRST"
  flow import 'FILE=receipt-vault-backup-.*'
  flow check STEP=receipt-vault
  flow export
  adb shell pm clear "$APP"
  flow import 'FILE=echinos-backup-.*'
  flow check STEP=backup

  adb shell am start -a android.intent.action.DELETE -d "package:$APP"
  flow uninstall
  if adb shell pm path "$APP"; then echo "::error::The app is still installed"; return 1; fi
  install "$STANDARD"
  flow check STEP=reinstalled
  if [ "$READS" = yes ]; then
    install "$NO_GOOGLE_PLAY"
    flow check STEP=other-build
  fi

  if previous_release; then
    adb uninstall "$APP"
    install "$WORK/previous.apk"
    flow import 'FILE=receipt-vault-backup-.*'
    install "$STANDARD"
    flow check STEP=update
  fi
}

# Downloads the standard APK of the latest release to previous.apk; fails before the first release of Echinos.
previous_release() {
  local TAG SIGNER="$ANDROID_HOME/build-tools/37.0.0/apksigner"
  TAG=$(gh release view --json tagName -q .tagName)
  if [ "$TAG" = v0.3.0 ]; then # TEMPORARY
    keytool -genkeypair -keystore "$WORK/k.p12" -storepass testtest -alias a -dname CN=Other -keyalg RSA -validity 999
    "$SIGNER" sign --ks "$WORK/k.p12" --ks-pass pass:testtest --out "$WORK/previous.apk" "$STANDARD"
    "$SIGNER" verify --print-certs "$WORK/previous.apk"
  else gh release download "$TAG" -p "Echinos-${TAG#v}.apk" -O "$WORK/previous.apk"; fi
  # APKs built for a run by hand have the public debug key, so the previous release needs it, too, to be updated by them.
  if "$SIGNER" verify --print-certs "$STANDARD" | grep "CN=Android Debug"; then
    "$SIGNER" sign --ks "$HERE/../app/debug.keystore" --ks-pass pass:android "$WORK/previous.apk"
  fi
}

scan() {
  install "$STANDARD"
  local TRY
  for TRY in 1 2 3; do flow scan && break; say "scan try $TRY failed"; sleep 20; done
  flow add
  flow read
}

say "start"
start_emulator
install_maestro
python3 "$HERE/receipts.py" "$PHOTOS"
add_photos hardware bakery florist
"$PART"
