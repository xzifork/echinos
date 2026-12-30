#!/usr/bin/env bash
# Checks an APK that Gradle built, in app/build/outputs/apk:
#
#   scripts/check-apk.sh standard|noGooglePlay debug|release <versionCode> <versionName> fixed|public
#
# - It asks for no network permission (fully offline), and for none of those WorkManager's manifest adds (wake lock, boot,
#   foreground service), which app/src/main/AndroidManifest.xml removes.
# - Only the build without Google Play services holds a text recognition model (scripts/check-recognizer-wiring.sh).
# - It has the app's id and launcher label and the given version, and is not debuggable.
# - It is signed with the given key only: the fixed one, which every published APK needs, because another cannot update the
#   installed app without an uninstall, which deletes all receipts; or the public app/debug.keystore, for tests.
#
# Needs aapt2, apksigner and dexdump (Android's build tools) on the PATH. Exits 1 with ::error:: lines when a check fails.
set -euo pipefail

USAGE="usage: check-apk.sh standard|noGooglePlay debug|release <versionCode> <versionName> fixed|public"
BUILD="${1:?$USAGE}" TYPE="${2:?$USAGE}" VERSION_CODE="${3:?$USAGE}" VERSION_NAME="${4:?$USAGE}" KEY="${5:?$USAGE}"
cd "$(dirname "${BASH_SOURCE[0]}")/.."
APK="app/build/outputs/apk/$BUILD/$TYPE/app-$BUILD-$TYPE.apk"

case "$TYPE" in
  debug) ID=io.github.xzifork.echinos.debug LABEL="Echinos Debug" ;;
  release) ID=io.github.xzifork.echinos LABEL=Echinos ;;
  *) echo "$USAGE" >&2; exit 2 ;;
esac
# SHA-256 of the certificates, which every APK contains, so they are public.
case "$KEY" in
  fixed) CERTIFICATE=49f07e716ed20196ed91a96640193e64ed1a66f356197e52b3708093125b6907 ;;
  public) CERTIFICATE=22f15359d0f26a9247452beacffc255c382daa3eecf23dc7f7fba35246cd4161 ;;
  *) echo "$USAGE" >&2; exit 2 ;;
esac

FAIL=0
fail() {
  echo "::error::$APK $1"
  FAIL=1
}

PERMISSIONS=$(aapt2 dump permissions "$APK")
echo "$PERMISSIONS"
grep -q '^package:' <<< "$PERMISSIONS" || fail "shows no permissions list"
if grep -E "android.permission.(INTERNET|ACCESS_NETWORK_STATE)" <<< "$PERMISSIONS"; then
  fail "requests a network permission, which violates the fully-offline constraint"
fi
if grep -E "android.permission.(WAKE_LOCK|RECEIVE_BOOT_COMPLETED|FOREGROUND_SERVICE)" <<< "$PERMISSIONS"; then
  fail "requests a wake lock, boot or foreground service permission"
fi

DEXDUMP="$(command -v dexdump)" scripts/check-recognizer-wiring.sh "$BUILD" "$APK" || FAIL=1

BADGING=$(aapt2 dump badging "$APK")
grep -E "^(package:|application-label:|application-debuggable)" <<< "$BADGING" || true
grep -qF "package: name='$ID' versionCode='$VERSION_CODE' versionName='$VERSION_NAME'" <<< "$BADGING" ||
  fail "is not $ID with versionCode $VERSION_CODE and versionName $VERSION_NAME"
grep -qxF "application-label:'$LABEL'" <<< "$BADGING" || fail "does not have the launcher label '$LABEL'"
if grep -q '^application-debuggable' <<< "$BADGING"; then
  fail "is debuggable"
fi

if SIGNING=$(apksigner verify --print-certs "$APK" 2>&1); then
  # Every signature scheme must name the same certificate. What stands before "certificate SHA-256 digest:" differs between
  # versions of apksigner.
  ACTUAL=$(sed -nE 's/^.*certificate SHA-256 digest:[[:space:]]*([0-9a-f]+).*$/\1/p' <<< "$SIGNING" | sort -u | paste -sd ' ' -)
  [ "$ACTUAL" = "$CERTIFICATE" ] ||
    fail "is not signed with the $KEY key (expected certificate SHA-256 $CERTIFICATE, got '${ACTUAL:-none}'). Without the SIGNING_* repository secrets the build falls back to the public debug key."
else
  echo "$SIGNING"
  fail "has a signature that apksigner cannot verify"
fi

[ "$FAIL" -eq 0 ] && echo "$APK: every check passed ($KEY key)"
exit "$FAIL"
