#!/usr/bin/env bash
# run.sh IMAGE PART OUT: starts an emulator with the system image IMAGE ("android-30;google_apis") and drives the
# release app (./gradlew assembleRelease) in it like a user, with Maestro. OUT gets screenshots and logs. PART is one of
#
#   use     add photos, have them read, type values, open every screen, share, save to the gallery, come back after Android
#           ended the process
#   long    a very long receipt
#   backup  a backup of Receipt Vault, a backup of Echinos into an empty app
#   update  over the previous release, uninstalled with the data kept and installed again, without Google Play services, to
#           the other build
#
# Only what a real Android with the shrunk app can show and the unit tests cannot. Run by .github/workflows/android-ci.yml.
set -euo pipefail

IMAGE="$1"
PART="$2"
OUT="$(mkdir -p "$3" && cd "$3" && pwd)"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
STANDARD="$HERE/../app/build/outputs/apk/standard/release/app-standard-release.apk"
NO_GOOGLE_PLAY="$HERE/../app/build/outputs/apk/noGooglePlay/release/app-noGooglePlay-release.apk"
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

# until_not MESSAGE COMMAND…: waits until COMMAND fails, because Android removes apps and processes in the background.
until_not() {
  local MESSAGE="$1" TRY
  shift
  for TRY in {1..20}; do
    "$@" || return 0
    sleep 1
  done
  fail "$MESSAGE"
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
  sdkmanager platform-tools emulator "build-tools;37.0.0" "$PACKAGE" > /dev/null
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

# add_receipts [APP=…]: three receipts, two with typed values, one in the trash. Reading them sorts the list anew, so that
# comes before anything there is tapped.
add_receipts() {
  flow add "$@"
  if [ "$READS" = yes ]; then flow read "$@"; fi
  flow type "$@"
}

use() {
  install "$APK"
  add_receipts
  flow screens

  flow share
  # The copy in the gallery is one of the photos, byte for byte.
  adb shell cat "/sdcard/Pictures/Echinos/*" > "$WORK/copy"
  sha256sum "$PHOTOS"/* | grep "$(sha256sum < "$WORK/copy" | cut -d ' ' -f 1)"

  flow draft
  adb shell am kill "$APP"
  until_not "Android did not end the process" adb shell pidof "$APP"
  flow draft-back
}

long() {
  install "$APK"
  add_photos long.jpg
  flow long "READS=$READS"
  shown long
}

backup() {
  local RECEIPT_VAULT=com.receiptvault.app
  gh release download v0.3.0 -p "$RECEIPT_VAULT_APK" -D "$WORK"
  install "$WORK/$RECEIPT_VAULT_APK"
  add_receipts "APP=$RECEIPT_VAULT"
  flow export "APP=$RECEIPT_VAULT"
  adb uninstall "$RECEIPT_VAULT"

  install "$APK"
  flow import 'FILE=receipt-vault-backup-.*'
  check receipt-vault
  flow export
  adb shell pm clear "$APP"
  flow import 'FILE=echinos-backup-.*'
  check backup
}

update() {
  local TAG
  # The newest release this commit's history holds: a branch from before a later one has a lower versionCode, and Android
  # refuses to install that over it.
  TAG=$(git -C "$HERE" describe --tags --abbrev=0 --match 'v*')
  if [ "$TAG" = v0.3.0 ]; then
    # That release was still Receipt Vault, another app.
    cp "$STANDARD" "$WORK/previous.apk"
  else
    gh release download "$TAG" -p "Echinos-${TAG#v}.apk" -O "$WORK/previous.apk"
  fi
  # A release has the real key. Signed like this commit's APKs, it can be updated by them.
  "$ANDROID_HOME/build-tools/37.0.0/apksigner" sign \
    --ks "$HERE/../app/debug.keystore" --ks-pass pass:android "$WORK/previous.apk"
  install "$WORK/previous.apk"
  # The standard build reads nothing here: Google Play services would need internet for it.
  flow add
  flow type
  install "$STANDARD"
  check update

  adb shell am start -a android.intent.action.DELETE -d "package:$APP"
  flow uninstall
  until_not "The app is still installed" adb shell pm path "$APP"
  install "$STANDARD"
  check reinstalled

  adb shell pm disable-user --user 0 com.google.android.gms
  flow without-play-services
  adb shell dumpsys activity activities | grep "ResumedActivity.*chrome"
  adb shell pm enable com.google.android.gms
  if [ "$READS" = yes ]; then
    install "$NO_GOOGLE_PLAY"
    flow read-typed
    check other-build
  fi
}

say "start"
install_maestro &
MAESTRO=$!
start_emulator
wait "$MAESTRO"
python3 "$HERE/receipts.py" "$PHOTOS"
add_photos hardware.jpg bakery.heic florist.webp
"$PART"
