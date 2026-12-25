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
ARCORE_AAR=${ARCORE_AAR:-$SDK/libs/arcore/1.58.0/core-1.58.0.aar}
ARCORE_URL=https://dl.google.com/dl/android/maven2/com/google/ar/core/1.58.0/core-1.58.0.aar
ARCORE_SHA256=250533f8e8a3190db715bdb704ae6c757d3fe9dac094690c35351d98ddc4a567
ARCORE_LIBS="libarcore_sdk_c.so libarcore_sdk_jni.so"
ORT_AAR=${ORT_AAR:-$SDK/libs/onnxruntime/1.23.2/onnxruntime-android-1.23.2.aar}
ORT_URL=https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.23.2/onnxruntime-android-1.23.2.aar
ORT_SHA256=82048d1f462218adae4ba76477089ab0ba76093d84f733540066db1a8ba6b827
ORT_LIBS="libonnxruntime.so libonnxruntime4j_jni.so"
CUTOUT_MODEL=${CUTOUT_MODEL:-$ASSET_SOURCE/u2net.onnx}
CUTOUT_URL=https://github.com/danielgatis/rembg/releases/download/v0.0.0/u2net.onnx
CUTOUT_SHA256=8d10d2f3bb75ae3b6d527c77944fc5e7dcd94b29809d47a739a7a728a912b491
for pinned in "ORT_AAR $ORT_AAR $ORT_URL $ORT_SHA256" "CUTOUT_MODEL $CUTOUT_MODEL $CUTOUT_URL $CUTOUT_SHA256"; do
  set -- $pinned
  if [ ! -f "$2" ]; then
    echo "MISSING $1: $2 (fetch it: curl -fL -o \"$2\" $3)" >&2
    exit 1
  fi
  if [ "$(sha256sum "$2" | cut -d' ' -f1)" != "$4" ]; then
    echo "$1 $2 does not have SHA-256 $4" >&2
    exit 1
  fi
done
if [ ! -f "$ARCORE_AAR" ]; then
  echo "MISSING ARCORE_AAR: $ARCORE_AAR (fetch it: curl -fL -o \"$ARCORE_AAR\" $ARCORE_URL)" >&2
  exit 1
fi
if [ "$(sha256sum "$ARCORE_AAR" | cut -d' ' -f1)" != "$ARCORE_SHA256" ]; then
  echo "ARCORE_AAR $ARCORE_AAR does not have SHA-256 $ARCORE_SHA256" >&2
  exit 1
fi

rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/assets" "$OUT/arcore" "$OUT/ort"
unzip -q -o "$ARCORE_AAR" classes.jar 'jni/arm64-v8a/*.so' -d "$OUT/arcore"
ARCORE_JAR="$OUT/arcore/classes.jar"
unzip -q -o "$ORT_AAR" classes.jar 'jni/arm64-v8a/*.so' -d "$OUT/ort"
ORT_JAR="$OUT/ort/classes.jar"
cp "$CUTOUT_MODEL" "$OUT/assets/u2net.onnx"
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
for lib in $ARCORE_LIBS; do cp "$OUT/arcore/jni/arm64-v8a/$lib" "$OUT/native/lib/arm64-v8a/$lib"; done
for lib in $ORT_LIBS; do cp "$OUT/ort/jni/arm64-v8a/$lib" "$OUT/native/lib/arm64-v8a/$lib"; done

"$BUILD_TOOLS/aapt2.exe" compile --dir "$HERE/res" -o "$OUT/res.zip"

"$BUILD_TOOLS/aapt2.exe" link -o "$OUT/base.apk" -I "$ANDROID_JAR" --manifest "$HERE/AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 34 -A "$OUT/assets" -0 bin -0 wav -0 onnx "$OUT/res.zip"

"$JAVAC" --release 8 -Xlint:-options -d "$OUT/classes" -cp "$ANDROID_JAR;$(cygpath -m "$ARCORE_JAR");$(cygpath -m "$ORT_JAR")" "$HERE"/src/local/pcphone/*.java

cygpath -m "$OUT"/classes/local/pcphone/*.class > "$OUT/d8-classes.txt"
cygpath -m "$ARCORE_JAR" >> "$OUT/d8-classes.txt"
cygpath -m "$ORT_JAR" >> "$OUT/d8-classes.txt"
"$BUILD_TOOLS/d8.bat" --min-api 26 --lib "$ANDROID_JAR" --output "$OUT/dex" "@$OUT/d8-classes.txt"

cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && "$BUILD_TOOLS/aapt.exe" add "$OUT/unsigned.apk" classes.dex)
(cd "$OUT/native" && "$BUILD_TOOLS/aapt.exe" add "$OUT/unsigned.apk" lib/arm64-v8a/libpcwhisper.so)
for lib in $ARCORE_LIBS $ORT_LIBS; do (cd "$OUT/native" && "$BUILD_TOOLS/aapt.exe" add "$OUT/unsigned.apk" "lib/arm64-v8a/$lib"); done

"$BUILD_TOOLS/zipalign.exe" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

if [ ! -f "$KEYSTORE" ]; then
  "$KEYTOOL" -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android -alias pcphone -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=PC Phone"
fi

"$BUILD_TOOLS/apksigner.bat" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android --out "$OUT/pcphone.apk" "$OUT/aligned.apk"

echo "BUILT $OUT/pcphone.apk"
