#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_SDK_ROOT:-$HOME/workspace/tools/android-sdk}"
if ! command -v javac >/dev/null 2>&1 && [ -x "$HOME/workspace/tools/jdk/bin/javac" ]; then
  PATH="$HOME/workspace/tools/jdk/bin:$PATH"
fi
PLATFORM="$SDK/platforms/android-35/android.jar"
BT="$SDK/build-tools/35.0.0"
OUT="build"
rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex"

"$BT/aapt2" compile --dir res -o "$OUT/compiled.zip"
"$BT/aapt2" link -o "$OUT/unsigned.apk" -I "$PLATFORM" \
  --manifest AndroidManifest.xml \
  --min-sdk-version 31 --target-sdk-version 35 \
  --version-code 5 --version-name 1.4 \
  "$OUT/compiled.zip"

find src -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$PLATFORM" \
  -d "$OUT/classes" @"$OUT/sources.txt"

"$BT/d8" --lib "$PLATFORM" --min-api 31 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

cd "$OUT/dex" && zip -q ../unsigned.apk classes.dex && cd ../..
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

KEYSTORE="${CAR_HOTSPOT_KEYSTORE:-$HOME/workspace/tools/car-hotspot.keystore}"
# Signing password comes from the environment, never from the repo:
#   export CAR_HOTSPOT_KEYSTORE_PASS='...'
# or put that line in ~/.config/car-hotspot/signing.env (outside the repo).
if [ -z "${CAR_HOTSPOT_KEYSTORE_PASS:-}" ] && [ -f "$HOME/.config/car-hotspot/signing.env" ]; then
  . "$HOME/.config/car-hotspot/signing.env"
fi
if [ -z "${CAR_HOTSPOT_KEYSTORE_PASS:-}" ]; then
  echo "Set CAR_HOTSPOT_KEYSTORE_PASS to sign the APK." >&2
  exit 1
fi
if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  keytool -genkeypair -keystore "$KEYSTORE" \
    -storepass "$CAR_HOTSPOT_KEYSTORE_PASS" -keypass "$CAR_HOTSPOT_KEYSTORE_PASS" \
    -alias carhotspot -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=CarHotspot, C=TW" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass "pass:$CAR_HOTSPOT_KEYSTORE_PASS" \
  --key-pass "pass:$CAR_HOTSPOT_KEYSTORE_PASS" --out "$OUT/car-hotspot.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify --verbose "$OUT/car-hotspot.apk" > "$OUT/verify.txt"; head -5 "$OUT/verify.txt"
"$BT/aapt2" dump badging "$OUT/car-hotspot.apk" > "$OUT/badging.txt"; head -5 "$OUT/badging.txt"
ls -lh "$OUT/car-hotspot.apk"
