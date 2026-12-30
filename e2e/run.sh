#!/usr/bin/env bash
# run.sh IMAGE PART APKS OUT: starts an emulator with the system image IMAGE ("android-30;google_apis") and drives the
# release app in it like a user, with Maestro. APKS is app/build/outputs/apk with the release APKs of both builds, OUT gets
# screenshots and logs. PART is one of
#
#   use     add photos, have them read, type values, open every screen, share, save to the gallery, come back after Android
#           ended the process, a very long receipt
#   backup  a backup of Receipt Vault, a backup of Echinos into an empty app, uninstalling with the data kept
#   update  over the previous release, and to the other build
#
# Only what a real Android with the shrunk app can show and the unit tests cannot. Run by .github/workflows/android-ci.yml.
set -euo pipefail

IMAGE="$1"
PART="$2"
STANDARD="$3/standard/release/app-standard-release.apk"
NO_GOOGLE_PLAY="$3/noGooglePlay/release/app-noGooglePlay-release.apk"
OUT="$(mkdir -p "$4" && cd "$4" && pwd)"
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
  READS=no APK="$STANDARD" RECEIPT_VAULT_APK=ReceiptVault-0.3.0.apk
else
  READS=yes APK="$NO_GOOGLE_PLAY" RECEIPT_VAULT_APK=ReceiptVault-0.3.0-no-google-play.apk
fi

say() { echo "$(date +%T) $*"; }

fail() {
  echo "::error::$*"
  exit 1
}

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
  emulator -avd e2e -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 4096 -cores 4 \
    > "$OUT/emulator.txt" 2>&1 &
  trap finish EXIT
  # adb loses the emulator now and then while it starts.
  timeout 300 bash -c \
    'until adb shell "[ \$(getprop sys.boot_completed) = 1 ] && [ -d /sdcard/Pictures ]" 2> /dev/null; do sleep 1; done'
  # Without internet Google's apps do not update themselves during the tests; the app needs none.
  adb shell cmd connectivity airplane-mode enable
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

# check STEP: the receipts of flows add and type are still there.
check() {
  flow check "STEP=$1"
  shown "$1"
}

# shown NAME: the screenshots NAME-….png of open receipts show their images.
shown() {
  find "$OUT" -name "$1-*.png" -print0 | xargs -0 python3 "$HERE/shown.py"
}

# Over an installed version, too, whose data stays.
install() {
  say "install $1"
  adb install -r "$1"
}

# add_photos FILE…: puts these made-up receipts among the phone's photos.
add_photos() {
  local FILE
  for FILE in "$@"; do adb push "$PHOTOS/$FILE" /sdcard/Pictures/; done
  adb shell content call --method scan_volume --uri content://media --arg external_primary > /dev/null
}

use() {
  install "$APK"
  flow add
  if [ "$READS" = yes ]; then flow read; fi
  flow type
  flow screens

  flow share
  # The copy in the gallery is one of the photos, byte for byte.
  adb shell cat "/sdcard/Pictures/Echinos/*" > "$WORK/copy"
  sha256sum "$PHOTOS"/* | grep "$(sha256sum < "$WORK/copy" | cut -d ' ' -f 1)"

  flow draft
  adb shell am kill "$APP"
  if adb shell pidof "$APP"; then fail "Android did not end the process"; fi
  flow draft-back

  add_photos long.jpg
  flow long "READS=$READS"
  shown long
}

backup() {
  local RECEIPT_VAULT=com.receiptvault.app
  gh release download v0.3.0 -p "$RECEIPT_VAULT_APK" -D "$WORK"
  install "$WORK/$RECEIPT_VAULT_APK"
  flow add "APP=$RECEIPT_VAULT"
  flow type "APP=$RECEIPT_VAULT"
  flow export "APP=$RECEIPT_VAULT"
  adb uninstall "$RECEIPT_VAULT"

  install "$APK"
  flow import 'FILE=receipt-vault-backup-.*'
  check receipt-vault
  flow export
  adb shell pm clear "$APP"
  flow import 'FILE=echinos-backup-.*'
  check backup

  adb shell am start -a android.intent.action.DELETE -d "package:$APP"
  flow uninstall
  if adb shell pm path "$APP"; then fail "The app is still installed"; fi
  install "$APK"
  check reinstalled
}

update() {
  local TAG SIGNER="$ANDROID_HOME/build-tools/37.0.0/apksigner"
  # Unlike this commit's, a release has the real key; with the same public key it can be updated.
  TAG=$(gh release view --json tagName -q .tagName)
  # TEMPORARY
  cp "$STANDARD" "$WORK/previous.apk"
  "$SIGNER" sign --ks "$HERE/../app/debug.keystore" --ks-pass pass:android "$WORK/previous.apk"
  install "$WORK/previous.apk"
  flow add
  flow type
  install "$STANDARD"
  check update
  if [ "$READS" = yes ]; then
    install "$NO_GOOGLE_PLAY"
    check other-build
  fi
}

probe() { # TEMPORARY
  local D N
  install "$APK"
  add_photos long.jpg
  flow p-add
  for D in 50 100 150 200; do
    flow p-tap "D=$D" "N=top$D" || say "STATUS $?"
    adb shell dumpsys input > "$OUT/input-top$D.txt"
  done
  flow p-scroll || say "STATUS $?"
  for D in 50 100 150 200; do
    flow p-tap "D=$D" "N=end$D" || say "STATUS $?"
    adb shell dumpsys input > "$OUT/input-end$D.txt"
  done
  for N in 1 2 3 4 5 6 7 8; do
    flow p-start || { say "STATUS $?"; ls -laR "$OUT/p-start" | tail -20; find "$OUT/p-start" -name maestro.log -exec tail -30 {} +; adb shell getprop sys.boot_completed; }
  done
}

say "start"
start_emulator
install_maestro
python3 "$HERE/receipts.py" "$PHOTOS"
add_photos hardware.jpg bakery.heic florist.webp
"$PART"
