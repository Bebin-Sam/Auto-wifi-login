#!/usr/bin/env bash
# Build a signed debug APK of Auto WiFi Login.
#
# Needs: a JDK (17+) and the Android SDK command-line tools with
#   platforms;android-34  and  build-tools;35.0.0
# Point ANDROID_HOME at your SDK, then run:  bash build.sh
set -e
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1)"
PLAT="$SDK/platforms/android-34/android.jar"
[ -n "$BT" ] && [ -f "$PLAT" ] || { echo "Android SDK not found. Set ANDROID_HOME and install platforms;android-34 and build-tools."; exit 1; }

rm -rf build && mkdir -p build/classes build/dex build/gen
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/base.apk -I "$PLAT" --manifest AndroidManifest.xml build/res.zip --java build/gen
javac -source 11 -target 11 -nowarn -cp "$PLAT" -d build/classes $(find src build/gen -name '*.java')
"$BT/d8" --min-api 26 --lib "$PLAT" --output build/dex $(find build/classes -name '*.class')
cp build/base.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk

# A debug keystore is fine for sideloading. Create one on first run.
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -alias wifi -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass android -keypass android -dname "CN=Auto WiFi Login"
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android \
  --out WiFi-Auto-Login.apk build/aligned.apk
"$BT/apksigner" verify WiFi-Auto-Login.apk && echo "Built: android/WiFi-Auto-Login.apk"
