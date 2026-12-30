#!/usr/bin/env bash
# build-updates.sh: builds the release app of this commit in three versions, one after the other, the way release.yml does
# (only the signature is that of app/debug.keystore), into e2e/updates. other-key.apk is the second one with another key.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
OUT=e2e/updates
APK=app/build/outputs/apk/standard/release/app-standard-release.apk
mkdir -p "$OUT"
cp app/release.properties "$OUT/release.properties"
trap 'mv "$OUT/release.properties" app/release.properties' EXIT
CODE=$(sed -n 's/^versionCode=//p' app/release.properties)
for VERSION in 0.4.0 0.5.0 0.6.0; do
  CODE=$((CODE + 1))
  sed -i "s/^versionCode=.*/versionCode=$CODE/" app/release.properties
  VERSION_RELEASE_TAG="v$VERSION" ./gradlew assembleStandardRelease --stacktrace
  cp "$APK" "$OUT/Echinos-$VERSION.apk"
done
keytool -genkeypair -keystore "$OUT/other.p12" -storepass android -alias other -keyalg RSA -dname CN=Other -validity 2
"$ANDROID_HOME/build-tools/37.0.0/apksigner" sign --ks "$OUT/other.p12" --ks-pass pass:android \
  --out "$OUT/other-key.apk" "$OUT/Echinos-0.5.0.apk"
