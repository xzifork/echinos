# shellcheck shell=bash
# The self-update parts of run.sh, which sources this file: the release app updates itself from version 0.0.1 to 0.0.2 (this
# commit built twice, by end-to-end-tests.yml) with GitHub played by github.py. Needs an emulator that asks GITHUB_ADDRESS for
# names (-dns-server) and lets adb be root, and openssl, keytool and sudo on this machine.

OLD=0.0.1
VERSION=0.0.2
# An address nobody has (RFC 5737). Not a private one, because Android 17 asks the user before an app reaches the local network.
GITHUB_ADDRESS=203.0.113.1
UPDATES="$(mktemp -d)"

self_update_test() {
  maestro_test -e "VERSION=$VERSION" ".maestro/self-update/$1.yaml"
}

prepare_updates() {
  cp app/build/outputs/apk/update/release/app-standard-release.apk "$UPDATES/update.apk"
  keytool -genkeypair -keystore "$UPDATES/other.p12" -storepass android -alias other -keyalg RSA -dname CN=Other -validity 2
  "$BUILD_TOOLS/apksigner" sign --ks "$UPDATES/other.p12" --ks-pass pass:android \
    --out "$UPDATES/other-key.apk" "$UPDATES/update.apk"
}

start_github() {
  # A certificate authority for this one run, and GitHub's names signed by it.
  (
    cd "$UPDATES"
    openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj "/CN=End-to-end tests" -keyout ca.key -out ca.pem \
      -addext basicConstraints=critical,CA:TRUE -addext keyUsage=critical,keyCertSign
    openssl req -newkey rsa:2048 -nodes -subj "/CN=github.com" -keyout server.key -out server.csr
    openssl x509 -req -in server.csr -CA ca.pem -CAkey ca.key -CAcreateserial -days 2 -out server.crt \
      -extfile <(echo "subjectAltName=DNS:api.github.com,DNS:github.com,DNS:release-assets.githubusercontent.com")
    cat server.key server.crt > server.pem
  ) 2> /dev/null
  sudo sysctl -q net.ipv4.ip_unprivileged_port_start=53
  sudo ip address add "$GITHUB_ADDRESS/32" dev lo
  .maestro/scripts/github.py "$GITHUB_ADDRESS" "$UPDATES" "$VERSION" > "$OUT/github.txt" 2>&1 &
  timeout 10 bash -c "until grep -q ready '$OUT/github.txt'; do sleep 0.2; done"
}

# Until its next start the emulator trusts GitHub's stand-in like any certificate authority Android comes with.
trust_github() {
  local NAME
  NAME="$(openssl x509 -subject_hash_old -noout -in "$UPDATES/ca.pem").0"
  # adb loses the emulator while it starts anew as root.
  timeout 90 bash -c 'until adb root && sleep 2 && [ "$(adb shell id -u)" = 0 ]; do sleep 1; done' 2> /dev/null
  adb push "$UPDATES/ca.pem" "/data/local/tmp/$NAME"
  adb push .maestro/scripts/trust.sh /data/local/tmp/trust.sh
  adb shell sh /data/local/tmp/trust.sh "/data/local/tmp/$NAME"
}

online() {
  adb shell cmd connectivity airplane-mode disable
  # shellcheck disable=SC2016
  timeout 90 adb shell 'until dumpsys connectivity | grep -q "NetworkAgentInfo.*VALIDATED"; do sleep 1; done'
}

installed() {
  adb shell dumpsys package "$APP" | grep "versionName=$1\$"
}

# Maestro's killApp does nothing and says nothing when the app is still in the foreground.
not_running() {
  if adb shell pidof "$APP"; then
    echo "The app is running"
    exit 1
  fi
}

# The files the download service keeps.
downloaded() {
  adb shell find /data/data/com.android.providers.downloads -name "'*.apk'"
}

# asked_for_the_rest LINES: since line LINES of its log GitHub was asked for the rest of the file, not for all of it.
asked_for_the_rest() {
  timeout 240 bash -c "until tail -n +$(($1 + 1)) '$OUT/github.txt' | grep ' 206 .* bytes=[1-9]'; do sleep 1; done"
  if tail -n "+$(($1 + 1))" "$OUT/github.txt" | grep " 200 release-assets"; then
    echo "The file was downloaded from its start"
    exit 1
  fi
}

# The whole way, the first time.
first() {
  adb shell appops set "$APP" REQUEST_INSTALL_PACKAGES default
  self_update_test found
  downloaded | grep .
  self_update_test updated
  installed "$VERSION"
  if downloaded | grep .; then
    echo "The used download is still there"
    exit 1
  fi
}

# The phone restarts between the download and the installation, and Android ends the app while the installer asks.
restart() {
  local BOOT_ID=/proc/sys/kernel/random/boot_id OLD_BOOT
  self_update_test before_restart
  OLD_BOOT=$(adb shell cat $BOOT_ID)
  adb reboot
  # The old system still answers for a moment, and adb loses the emulator now and then while the new one starts.
  timeout 300 bash -c "until adb shell '[ \$(cat $BOOT_ID) != $OLD_BOOT ] && [ \$(getprop sys.boot_completed) = 1 ] && \
    [ -d /sdcard/Pictures ]' 2> /dev/null; do sleep 1; done"
  trust_github
  online
  self_update_test after_restart
  adb shell "kill -9 \$(pidof $APP)"
  self_update_test accept
  installed "$VERSION"
}

refuse() {
  self_update_test refuse
  not_running
  self_update_test come_back
  installed "$OLD"
}

wrong_file() {
  self_update_test wrong_file
  installed "$OLD"
}

# The internet goes during the download and comes back: with the app closed, then with it open.
internet() {
  local LINES
  self_update_test leave_without_internet
  not_running
  LINES=$(wc -l < "$OUT/github.txt")
  online
  asked_for_the_rest "$LINES"
  not_running
  adb shell cmd statusbar expand-notifications
  self_update_test notification
  LINES=$(wc -l < "$OUT/github.txt")
  online
  asked_for_the_rest "$LINES"
  self_update_test finish_download
}

cancel() {
  self_update_test slow_download
  adb shell cmd statusbar expand-notifications
  self_update_test cancel_notification
}

# self_update SCENARIO…: each starts with version OLD just installed, Android's setting on, and no download.
self_update() {
  local SCENARIO
  prepare_updates
  start_github
  trust_github
  online
  for SCENARIO in "$@"; do
    echo "$(date +%T) $SCENARIO"
    adb uninstall "$APP" || true
    adb install "$STANDARD"
    adb shell appops set "$APP" REQUEST_INSTALL_PACKAGES allow
    adb shell pm clear com.android.providers.downloads
    curl -fsS http://127.0.0.1:8000/
    "$SCENARIO"
  done
  echo "$(date +%T) end"
}
