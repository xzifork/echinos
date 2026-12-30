#!/usr/bin/env bash
# run.sh PART OUT: drives the release app (./gradlew assembleRelease) in the running emulator like a user, with Maestro. OUT
# gets Maestro's screenshots and logs. PART is one of
#
#   use, long, backup  the flows in ../tests with that tag; each starts with an empty app
#   update             the flows in ../update: over the previous release, uninstalled with the data kept and installed again,
#                      without Google Play services, to the other build
#   self-update, self-update-problems
#                      the flows in ../self-update: the app finds, downloads and installs an update by itself, and each way
#                      that can go wrong (self_update.sh)
#
# Only what a real Android with the shrunk app can show and the unit tests cannot. Here is what Maestro cannot do: install
# APKs, put files on the phone, change Android's settings, and compare images. .github/workflows/end-to-end-tests.yml
# starts the emulators and runs it.
#
# Needs adb, maestro and Python with pillow, pillow-heif and opencv-python-headless on the PATH, and for "update"
# ANDROID_HOME, gh signed in and the release tags in the clone. Leaves in the emulator the app, the photos and airplane mode.
set -euo pipefail

PART="$1"
OUT="$(mkdir -p "$2" && cd "$2" && pwd)"
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
APP=io.github.xzifork.echinos
STANDARD=app/build/outputs/apk/standard/release/app-standard-release.apk
NO_GOOGLE_PLAY=app/build/outputs/apk/noGooglePlay/release/app-noGooglePlay-release.apk
PHOTOS="$(mktemp -d)"

# Android 11's emulator cannot run the ARM code of the bundled text recognition (its translation aborts), and its Google
# Play services are too old to read receipts. There the standard build runs, and nothing is read.
if [ "$(adb shell getprop ro.build.version.sdk)" = 30 ]; then
  READS=no APK="$STANDARD"
else
  READS=yes APK="$NO_GOOGLE_PLAY"
fi

maestro_test() {
  maestro test --test-output-dir "$OUT" "$@"
}

# put FOLDER FILE…: copies files into a folder of the phone's shared storage, where every app finds them. (Maestro's addMedia
# takes neither HEIC nor WebP.)
put() {
  local FOLDER="/sdcard/$1/"
  shift
  adb push "$@" "$FOLDER"
  adb shell content call --method scan_volume --uri content://media --arg external_primary > /dev/null
}

update() {
  local TAG PREVIOUS="$PHOTOS/previous.apk"
  # The newest release this commit's history holds: a branch from before a later one has a lower versionCode, and Android
  # refuses to install that over it.
  TAG=$(git describe --tags --abbrev=0 --match 'v*')
  # Its receipts are made by its own flows, because its buttons and texts can differ from this commit's.
  if [ "$TAG" = v0.3.0 ]; then
    # 0.3.0 was still Receipt Vault, another app: until 0.4.0 is out, this commit's own build stands in.
    cp "$STANDARD" "$PREVIOUS"
    cp -r .maestro "$PHOTOS"
  else
    gh release download "$TAG" -p "Echinos-${TAG#v}.apk" -O "$PREVIOUS"
    git archive "$TAG" .maestro | tar -x -C "$PHOTOS"
  fi
  # A release has the real key. Signed like this commit's APKs, it can be updated by them.
  "$ANDROID_HOME/build-tools/37.0.0/apksigner" sign --ks app/debug.keystore --ks-pass pass:android "$PREVIOUS"
  adb install "$PREVIOUS"
  # The standard build reads nothing here: Google Play services would need internet for it.
  maestro_test -e READS=no "$PHOTOS/.maestro/update/previous_release.yaml"
  adb install -r "$STANDARD"
  maestro_test .maestro/common/check_receipts.yaml

  adb shell am start -a android.intent.action.DELETE -d "package:$APP"
  maestro_test .maestro/update/uninstall.yaml
  # Android removes the app in the background.
  timeout 20 bash -c "while adb shell pm path $APP; do sleep 1; done"
  adb install "$STANDARD"
  maestro_test .maestro/common/check_receipts.yaml

  adb shell pm disable-user --user 0 com.google.android.gms
  # Without Chrome's welcome screens and its question about notifications (not on Android 11), which hide the page's address.
  adb shell am set-debug-app --persistent com.android.chrome
  adb shell 'echo "_ --disable-fre --no-default-browser-check --no-first-run" > /data/local/tmp/chrome-command-line'
  adb shell pm grant com.android.chrome android.permission.POST_NOTIFICATIONS || true
  maestro_test .maestro/update/without_play_services.yaml
  adb shell pm enable com.google.android.gms
  if [ "$READS" = yes ]; then
    adb install -r "$NO_GOOGLE_PLAY"
    maestro_test .maestro/update/other_build.yaml
  fi
}

# Without internet Google's apps do not update themselves during the tests; the app needs none.
adb shell cmd connectivity airplane-mode enable
python3 .maestro/scripts/receipts.py "$PHOTOS"
# Android says that it has started before the shared storage is there.
timeout 60 adb shell 'until [ -d /sdcard/Pictures ]; do sleep 1; done'
if [ "$PART" = long ]; then
  put Pictures "$PHOTOS/long.jpg"
else
  put Pictures "$PHOTOS"/{hardware.jpg,florist.webp,bakery.heic}
fi

if [ "$PART" = update ]; then
  update
elif [ "$PART" = self-update ]; then
  . .maestro/scripts/self_update.sh
  self_update first restart
elif [ "$PART" = self-update-problems ]; then
  . .maestro/scripts/self_update.sh
  self_update refuse wrong_file internet cancel
  # They have no receipts, so no photo to compare.
  exit
else
  adb install "$APK"
  OLD=app/src/test/resources/archives/receipt-vault-0.3.0.zip
  if [ "$PART" = backup ]; then
    put Download "$OLD"
    unzip -p "$OLD" receipts/379d88b1-c31f-4fba-a1f2-b8b37612203b/1.jpg > "$PHOTOS/noise.jpg"
    unzip -p "$OLD" receipts/670264d5-3d1d-49d1-bb05-4c27fbbda530/1.jpg > "$PHOTOS/white.jpg"
    unzip -p "$OLD" receipts/670264d5-3d1d-49d1-bb05-4c27fbbda530/2.png > "$PHOTOS/cyan.png"
    unzip -p "$OLD" receipts/670264d5-3d1d-49d1-bb05-4c27fbbda530/3.webp > "$PHOTOS/yellow.webp"
  fi
  maestro_test -e "READS=$READS" --include-tags "$PART" .maestro
  if [ "$PART" = use ]; then
    # The copy in the gallery is the photo, byte for byte.
    adb shell cat "/sdcard/Pictures/Echinos/*" | cmp - "$PHOTOS/bakery.heic"
    # Maestro's killApp does nothing and says nothing when the app is still in the foreground.
    adb logcat -b events -d | grep "am_kill.*$APP.*kill background" || {
      echo "process_death: Android did not kill the app"
      exit 1
    }
  fi
fi
python3 .maestro/scripts/shown.py "$PHOTOS" "$OUT"
