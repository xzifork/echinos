#!/usr/bin/env bash
# run.sh IMAGE PART OUT: starts an emulator with the system image IMAGE ("android-30;google_apis") and drives the
# release app (./gradlew assembleRelease) in it like a user, with Maestro. OUT gets screenshots and logs. PART is one of
#
#   use     add photos, have them read, type values, open every screen, share, save to the gallery, come back after Android
#           ended the process
#   long    a very long receipt
#   backup  a backup of Receipt Vault, a backup of Echinos into an empty app
#   self    the app updates itself, twice: found, downloaded and installed by a tap, and each way that can go wrong.
#           GitHub is played by github.py; the app is the release app as it is. Needs the APKs of build-updates.sh.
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
GITHUB_ADDRESS=203.0.113.1
UPDATES="$HERE/updates"
# UpdateMemory's file.
MEMORY=echinos_updates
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
  sdkmanager platform-tools emulator "build-tools;37.0.0" "$PACKAGE" > /dev/null
  mkdir -p "$ANDROID_AVD_HOME"
  local OPTIONS=()
  if [ "$PART" = self ]; then OPTIONS=(-dns-server "$GITHUB_ADDRESS"); fi
  echo no | avdmanager create avd -n e2e -d pixel_6 -k "$PACKAGE" > /dev/null
  emulator -avd e2e -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 4096 -cores 4 "${OPTIONS[@]}" \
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
  if adb shell pidof "$APP"; then fail "Android did not end the process"; fi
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
  TAG=$(gh release view --json tagName -q .tagName)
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
  if adb shell pm path "$APP"; then fail "The app is still installed"; fi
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

# github KEY=VALUE…: what the made-up GitHub does from now on; see github.py.
github() {
  local IFS='&'
  curl -fsS "http://127.0.0.1:8000/set?$*"
}

# Plays GitHub on an address nobody has (RFC 5737). It is not a private one, because Android 17 asks the user before an app
# reaches the local network.
start_github() {
  sudo sysctl -q net.ipv4.ip_unprivileged_port_start=53
  sudo ip address add "$GITHUB_ADDRESS/32" dev lo
  "$HERE/certificates.sh" "$UPDATES"
  "$HERE/github.py" "$GITHUB_ADDRESS" "$UPDATES" > "$OUT/github.txt" 2>&1 &
  timeout 10 bash -c "until grep -q ready '$OUT/github.txt'; do sleep 0.2; done"
}

# Until its next start the emulator trusts GitHub's stand-in like any certificate authority Android comes with.
trust_github() {
  local NAME
  NAME="$(openssl x509 -subject_hash_old -noout -in "$UPDATES/ca.pem").0"
  # adb loses the emulator while it starts anew as root.
  timeout 90 bash -c 'until adb root && sleep 2 && [ "$(adb shell id -u)" = 0 ]; do sleep 1; done' 2> /dev/null
  adb push "$UPDATES/ca.pem" "/data/local/tmp/$NAME"
  adb push "$HERE/trust.sh" /data/local/tmp/trust.sh
  adb shell sh /data/local/tmp/trust.sh "/data/local/tmp/$NAME"
}

online() {
  adb shell cmd connectivity airplane-mode disable
  # shellcheck disable=SC2016
  timeout 90 adb shell 'until dumpsys connectivity | grep -q "NetworkAgentInfo.*VALIDATED"; do sleep 1; done' ||
    fail "The emulator is not online"
}

installed() {
  adb shell dumpsys package "$APP" | grep "versionName=$1\$" || fail "Version $1 is not installed"
}

# Android ends the app although it can be seen, as when it needs the memory badly.
end_app() {
  adb shell "kill -9 \$(pidof $APP)"
  sleep 1
}

# Version 0.4.0 as after its installation, with the receipts, Android's switch on, and no download.
start_again() {
  # Android's log of the whole scenario.
  adb logcat -G 16M
  adb shell am force-stop "$APP"
  # Only an emulator installs an older version over a newer one.
  adb install -r -d "$UPDATES/Echinos-0.4.0.apk"
  adb shell "rm -f /data/data/$APP/shared_prefs/$MEMORY.xml"
  adb shell pm clear com.android.providers.downloads
  adb shell appops set "$APP" REQUEST_INSTALL_PACKAGES allow
  adb shell cmd statusbar collapse
  online
  github version=0.5.0 file=Echinos-0.5.0.apk damaged= rate=0 real= url=
}

# asked_for_the_rest LINES: since line LINES of its log GitHub was asked for the rest of the file, not for all of it.
asked_for_the_rest() {
  timeout 240 bash -c "until tail -n +$(($1 + 1)) '$OUT/github.txt' | grep ' 206 .* bytes=[1-9]'; do sleep 1; done" ||
    fail "The download does not go on from where it stopped"
  if tail -n "+$(($1 + 1))" "$OUT/github.txt" | grep " 200 release-assets"; then fail "The file was downloaded from its start"; fi
}

# The files the download service keeps.
downloaded() {
  adb shell find /data/data/com.android.providers.downloads -name "'*.apk'"
}

# The whole way, the first time.
first() {
  adb shell appops set "$APP" REQUEST_INSTALL_PACKAGES default
  flow update-found VERSION=0.5.0
  flow update-allow
  flow update-ready STEP=first
  [ -n "$(downloaded)" ] || fail "The download is not where it is looked for"
  flow update-install STEP=first
  flow update-accept STEP=first
  installed 0.5.0
  check first
  flow update-newest
  [ -z "$(downloaded)" ] || fail "The used download is still there: $(downloaded)"
}

# The next update, with a restart of the phone before it, and Android ends the app while the installer asks.
restart() {
  flow update-get VERSION=0.5.0
  flow update-ready STEP=restart
  adb logcat -d > "$OUT/logcat-before-restart.txt"
  adb reboot
  sleep 5
  timeout 300 bash -c \
    'until adb shell "[ \$(getprop sys.boot_completed) = 1 ] && [ -d /sdcard/Pictures ]" 2> /dev/null; do sleep 1; done'
  trust_github
  online
  flow update-reopen
  flow update-install STEP=restart
  end_app
  flow update-accept STEP=restart
  installed 0.5.0
  check restart
}

# The internet goes during the download and comes back: with the app closed, then with it open.
internet() {
  local LINES
  github rate=40000
  flow update-get VERSION=0.5.0
  flow update-no-internet
  flow update-leave
  if adb shell pidof "$APP"; then fail "Android did not end the process"; fi
  LINES=$(wc -l < "$OUT/github.txt")
  online
  asked_for_the_rest "$LINES"
  if adb shell pidof "$APP"; then fail "Something started the app"; fi
  adb shell cmd statusbar expand-notifications
  flow update-notification VERSION=0.5.0

  flow update-no-internet
  LINES=$(wc -l < "$OUT/github.txt")
  online
  asked_for_the_rest "$LINES"
  github rate=0
  flow update-ready STEP=internet
}

# Cancel in Android's notification.
cancel() {
  github rate=50000
  flow update-get VERSION=0.5.0
  adb shell cmd statusbar expand-notifications
  flow update-notification-cancel VERSION=0.5.0
}

# The user says no to the installer, and later leaves while it asks.
refuse() {
  flow update-get VERSION=0.5.0
  flow update-ready STEP=refuse
  flow update-install STEP=refuse
  flow update-refuse
  flow update-install STEP=leave
  flow update-leave
  if adb shell pidof "$APP"; then fail "Android did not end the process"; fi
  flow update-come-back
  # The question left open does not come back under the next one.
  flow update-install STEP=again
  flow update-refuse
  installed 0.4.0
}

# A file with another key, and one that is not what GitHub says.
wrong() {
  github file=other-key.apk
  flow update-get VERSION=0.5.0
  flow update-ready STEP=other-key
  flow update-other-key
  github file=Echinos-0.5.0.apk damaged=1
  flow update-again
  flow update-wrong-file
  installed 0.4.0
  github damaged=
  flow update-by-menu
  flow update-ready STEP=repaired
}

# The real GitHub, as far as it goes without a release.
real() {
  local FILE=ReceiptVault-0.3.0.apk
  gh release download v0.3.0 -p "$FILE" -D "$UPDATES" --clobber
  github real=api.github.com
  flow update-real-check
  github real=github.com,release-assets.githubusercontent.com version=0.7.0 "file=$FILE" \
    "url=https://github.com/$GITHUB_REPOSITORY/releases/download/v0.3.0/$FILE"
  flow update-get VERSION=0.7.0
  flow update-ready STEP=real
}

# Every scenario starts anew, so one that fails stops no other. SCENARIOS picks some.
self() {
  local SCENARIO STATUS FAILED=""
  start_github
  install "$UPDATES/Echinos-0.4.0.apk"
  flow add
  flow type
  trust_github
  for SCENARIO in ${SCENARIOS:-first restart internet cancel refuse wrong}; do
    say "SCENARIO $SCENARIO"
    set +e
    (
      set -e
      start_again
      "$SCENARIO"
    )
    STATUS=$?
    set -e
    if [ "$STATUS" -ne 0 ]; then
      FAILED+=" $SCENARIO"
      timeout 30 adb exec-out screencap -p > "$OUT/failed-$SCENARIO.png" || true
    fi
    say "SCENARIO $SCENARIO ends ($STATUS)"
  done
  if [ -n "$FAILED" ]; then fail "Failed:$FAILED"; fi
}

say "start"
install_maestro &
MAESTRO=$!
start_emulator
wait "$MAESTRO"
python3 "$HERE/receipts.py" "$PHOTOS"
add_photos hardware.jpg bakery.heic florist.webp
"$PART"
