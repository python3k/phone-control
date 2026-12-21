#!/usr/bin/env bash
set -euo pipefail

SDK=/c/Programs/android-sdk
BUILD_TOOLS=$SDK/build-tools/34.0.0
ANDROID_JAR=$SDK/platforms/android-34/android.jar
JAVAC=/c/Program\ Files/Eclipse\ Adoptium/jdk-17.0.12.7-hotspot/bin/javac
KEYTOOL=/c/Program\ Files/Eclipse\ Adoptium/jdk-17.0.12.7-hotspot/bin/keytool
KEYSTORE=$SDK/pcphone-debug.keystore
HERE=$(cd "$(dirname "$0")" && pwd)
[ -f "$HERE/build.local.sh" ] && . "$HERE/build.local.sh"
OUT=$HERE/build
ASSET_SOURCE=${ASSET_SOURCE:?set ASSET_SOURCE to the folder holding the model files}

rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/assets"
# aapt2 on Windows writes backslashes into the names of assets in subfolders, so the license files go in flat
for text in "$HERE"/licenses/*.txt; do cp "$text" "$OUT/assets/license-$(basename "$text")"; done
{ cat "$HERE/NOTICE"; echo; cat "$HERE/LICENSE"; } > "$OUT/assets/license-pc-phone.txt"
cp "$ASSET_SOURCE/ggml-base.bin" "$ASSET_SOURCE/ggml-tiny.bin" "$ASSET_SOURCE/ggml-silero-v6.2.0.bin" "$ASSET_SOURCE/jfk.wav" "$OUT/assets/"
BUILD_VERSION=unknown
if git -C "$HERE" rev-parse --short HEAD >/dev/null 2>&1; then
  BUILD_VERSION=$(git -C "$HERE" rev-parse --short HEAD)
  if [ -n "$(git -C "$HERE" status --porcelain)" ]; then
    BUILD_VERSION="$BUILD_VERSION-modified"
  fi
fi
printf '%s\n' "$BUILD_VERSION" > "$OUT/assets/build_version.txt"
"$HERE/native/build-native.sh" "$OUT/native"

"$BUILD_TOOLS/aapt2.exe" compile --dir "$HERE/res" -o "$OUT/res.zip"

"$BUILD_TOOLS/aapt2.exe" link -o "$OUT/base.apk" -I "$ANDROID_JAR" --manifest "$HERE/AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 34 -A "$OUT/assets" -0 bin -0 wav "$OUT/res.zip"

"$JAVAC" --release 8 -Xlint:-options -d "$OUT/classes" -cp "$ANDROID_JAR" "$HERE"/src/local/pcphone/*.java

cygpath -m "$OUT"/classes/local/pcphone/*.class > "$OUT/d8-classes.txt"
"$BUILD_TOOLS/d8.bat" --min-api 26 --lib "$ANDROID_JAR" --output "$OUT/dex" "@$OUT/d8-classes.txt"

cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && "$BUILD_TOOLS/aapt.exe" add "$OUT/unsigned.apk" classes.dex)
(cd "$OUT/native" && "$BUILD_TOOLS/aapt.exe" add "$OUT/unsigned.apk" lib/arm64-v8a/libpcwhisper.so)

"$BUILD_TOOLS/zipalign.exe" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

if [ ! -f "$KEYSTORE" ]; then
  "$KEYTOOL" -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android -alias pcphone -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=PC Phone"
fi

"$BUILD_TOOLS/apksigner.bat" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android --out "$OUT/pcphone.apk" "$OUT/aligned.apk"

echo "BUILT $OUT/pcphone.apk"
