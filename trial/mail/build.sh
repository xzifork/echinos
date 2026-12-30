#!/usr/bin/env bash
# build.sh NAME KIND OUT.apk: KIND mail (address and files), files (files only), address (address only)
set -euo pipefail
H="$(cd "$(dirname "$0")" && pwd)"; W=$(mktemp -d); B=$ANDROID_HOME/build-tools/37.0.0; J=$ANDROID_HOME/platforms/android-37.2/android.jar
ADDRESS='<intent-filter><action android:name="android.intent.action.VIEW"/><action android:name="android.intent.action.SENDTO"/><category android:name="android.intent.category.DEFAULT"/><category android:name="android.intent.category.BROWSABLE"/><data android:scheme="mailto"/></intent-filter>'
FILES='<intent-filter><action android:name="android.intent.action.SEND"/><action android:name="android.intent.action.SEND_MULTIPLE"/><category android:name="android.intent.category.DEFAULT"/><data android:mimeType="*/*"/></intent-filter>'
case $2 in files) ADDRESS= ;; address) FILES= ;; esac
cat > $W/AndroidManifest.xml <<X
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.example.$1">
<uses-sdk android:minSdkVersion="30" android:targetSdkVersion="37"/>
<application android:label="Trial $1"><activity android:name="t.Compose" android:exported="true">$ADDRESS$FILES</activity></application></manifest>
X
mkdir $W/c $W/d
javac -nowarn -source 17 -target 17 -cp $J -d $W/c $H/src/t/Compose.java
$B/d8 --release --min-api 30 --lib $J --output $W/d $(find $W/c -name '*.class')
$B/aapt2 link -I $J --manifest $W/AndroidManifest.xml -o $W/a.apk
(cd $W/d && zip -q $W/a.apk classes.dex)
$B/zipalign 4 $W/a.apk $W/b.apk
$B/apksigner sign --ks $H/../../app/debug.keystore --ks-pass pass:android --out $3 $W/b.apk
