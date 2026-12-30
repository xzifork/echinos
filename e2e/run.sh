#!/usr/bin/env bash
# run.sh IMAGE PART OUT: starts an emulator with the system image IMAGE ("android-30;google_apis") and drives the
# release app (./gradlew assembleRelease) in it like a user, with Maestro. OUT gets screenshots and logs. PART is one of
#
#   use     add photos, have them read, type values, open every screen, share, save to the gallery, come back after Android
#           ended the process
#   long    a very long receipt
#   backup  the backup of Receipt Vault 0.3.0 the unit tests have, a backup of Echinos into an empty app
#   update  over the previous release, uninstalled with the data kept and installed again, without Google Play services, to
#           the other build
#
# Only what a real Android with the shrunk app can show and the unit tests cannot. Run by .github/workflows/android-ci.yml.
#
# Needs Java, KVM, Python with pillow and pillow-heif, and for "update" gh signed in and the release tags in the clone.
# Installs what is missing of the Android SDK packages in ANDROID_HOME. Leaves the emulator running and its files and
# Maestro in a new folder in the system's temporary one.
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
  READS=no APK="$STANDARD"
else
  READS=yes APK="$NO_GOOGLE_PLAY"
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

# flow NAME [KEY=VALUE…]: runs flows/NAME.yaml.
flow() {
  local NAME="$1" ARGS=() VALUE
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

# put FOLDER FILE…: copies files into a folder of the phone's shared storage, where every app finds them.
put() {
  local FOLDER="/sdcard/$1/"
  shift
  adb push "$@" "$FOLDER"
  adb shell content call --method scan_volume --uri content://media --arg external_primary > /dev/null
}

# Three receipts, two with typed values, one in the trash. Reading them sorts the list anew, so that comes before anything
# there is tapped.
add_receipts() {
  flow add
  if [ "$READS" = yes ]; then flow read; fi
  flow type
}

# Android ends only an app that is already in the background.
survives_kill() {
  adb shell am kill "$APP"
  adb shell pidof "$APP"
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
  until_not "Android did not end the process" survives_kill
  flow draft-back
}

long() {
  install "$APK"
  put Pictures "$PHOTOS/long.jpg"
  flow long "READS=$READS"
  shown long
}

backup() {
  install "$APK"
  put Download "$HERE/../app/src/test/resources/archives/receipt-vault-0.3.0.zip"
  flow import 'FILE=receipt-vault-0\.3\.0.*' 'RECEIPTS=[56]'
  flow receipt-vault
  # Its three pages are a white JPEG, a cyan PNG and a yellow WebP.
  find "$OUT/receipt-vault" -name 'receipt-vault-[123].png' | sort | xargs python3 -c '
import sys
from PIL import Image
pages = [Image.open(path).convert("RGB") for path in sys.argv[1:]]
colours = [page.getpixel((page.width // 2, page.height * 2 // 5)) for page in pages]
print(colours)
if [[round(part / 255) for part in colour] for colour in colours] != [[1, 1, 1], [0, 1, 1], [1, 1, 0]]:
    sys.exit("The images of the old backup are not shown")'

  adb shell pm clear "$APP"
  add_receipts
  flow export
  adb shell pm clear "$APP"
  flow import 'FILE=echinos-backup-.*' RECEIPTS=3
  check backup
}

update() {
  local TAG
  # The newest release this commit's history holds: a branch from before a later one has a lower versionCode, and Android
  # refuses to install that over it.
  TAG=$(git -C "$HERE" describe --tags --abbrev=0 --match 'v*')
  # 0.3.0 was still Receipt Vault, another app: until 0.4.0 is out, this commit's own build stands in.
  [ "$TAG" = v0.3.0 ] && cp "$STANDARD" "$WORK/previous.apk" ||
    gh release download "$TAG" -p "Echinos-${TAG#v}.apk" -O "$WORK/previous.apk"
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
put Pictures "$PHOTOS"/{hardware.jpg,bakery.heic,florist.webp}
"$PART"
