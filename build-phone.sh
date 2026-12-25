#!/usr/bin/env bash
# Builds the PC Phone APK on the phone itself (Termux + Debian proot, arm64).
# Same steps and output layout as build.sh (the laptop build), with phone paths.
# The native library is prebuilt and only copied; it is never built here.
# Every path below can be overridden with the environment variable of the same name.
set -euo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
TERMUX_PREFIX=${TERMUX_PREFIX:-/data/data/com.termux/files/usr}

ANDROID_JAR=${ANDROID_JAR:-/sdcard/libs/android-34/android.jar}
ASSET_SOURCE=${ASSET_SOURCE:-/sdcard/Android/data/com.termux/files/workspace/models}
NATIVE_LIB=${NATIVE_LIB:-/sdcard/libs/whisper/arm64-v8a/libpcwhisper.so}
# Pinned inputs, checked by SHA-256 on every build (README, "Build inputs").
ANDROID_JAR_URL=https://dl.google.com/android/repository/platform-34-ext7_r03.zip
ANDROID_JAR_ZIP_SHA256=16fdb74c55e59ae3ef52def135aec713508467bd56d7dabcd8c9be31fa8b20f3
ANDROID_JAR_SHA256=6cea1df3efb77103ac3e2beb9bf4718964b0e0869ab16d39d29d5cbae1c147ad
# Built by us: native/build-native.sh with whisper.cpp (https://github.com/ggml-org/whisper.cpp) at commit c331e9c.
# After an intentional rebuild run with NATIVE_LIB_SHA256=<new value> (or skip) and update this constant.
NATIVE_LIB_SHA256=${NATIVE_LIB_SHA256:-4fd4689593a516df054b610f50ca686f984c297b938442d08fc2531f146d5e70}
# ARCore SDK from Google's Maven, cached outside the repo and checked by its SHA-256 on every build.
ARCORE_AAR=${ARCORE_AAR:-/sdcard/libs/arcore/1.58.0/core-1.58.0.aar}
ARCORE_URL=https://dl.google.com/dl/android/maven2/com/google/ar/core/1.58.0/core-1.58.0.aar
ARCORE_SHA256=250533f8e8a3190db715bdb704ae6c757d3fe9dac094690c35351d98ddc4a567
ARCORE_LIBS="libarcore_sdk_c.so libarcore_sdk_jni.so"
# ONNX Runtime from Maven Central and the U2-Net cut-out model from the rembg release, cached outside the repo and
# checked by their SHA-256 on every build. The model goes into the APK assets uncompressed.
ORT_AAR=${ORT_AAR:-/sdcard/libs/onnxruntime/1.23.2/onnxruntime-android-1.23.2.aar}
ORT_URL=https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.23.2/onnxruntime-android-1.23.2.aar
ORT_SHA256=82048d1f462218adae4ba76477089ab0ba76093d84f733540066db1a8ba6b827
ORT_LIBS="libonnxruntime.so libonnxruntime4j_jni.so"
CUTOUT_MODEL=${CUTOUT_MODEL:-/sdcard/models/cutout/u2net.onnx}
CUTOUT_URL=https://github.com/danielgatis/rembg/releases/download/v0.0.0/u2net.onnx
CUTOUT_SHA256=8d10d2f3bb75ae3b6d527c77944fc5e7dcd94b29809d47a739a7a728a912b491
KEYSTORE=${KEYSTORE:-/root/.pcphone-build/pcphone-debug.keystore}
AAPT2=${AAPT2:-$TERMUX_PREFIX/bin/aapt2}
AAPT=${AAPT:-$TERMUX_PREFIX/bin/aapt}
D8=${D8:-$TERMUX_PREFIX/bin/d8}
APKSIGNER=${APKSIGNER:-$TERMUX_PREFIX/bin/apksigner}
ZIPALIGN=${ZIPALIGN:-$TERMUX_PREFIX/bin/zipalign}
JAVAC=${JAVAC:-$(command -v javac || echo javac)}
OUT=${OUT:-/tmp/pcphone-build}

ASSETS="ggml-base.bin ggml-tiny.bin ggml-silero-v6.2.0.bin jfk.wav"

# Check every input first, list everything that is missing, then stop.
missing=""
need_file() { [ -f "$2" ] || missing="$missing\n  $1: $2"; }
need_exec() { [ -x "$2" ] || missing="$missing\n  $1 (tool): $2"; }
need_sha256() {
  if [ ! -f "$2" ]; then missing="$missing\n  $1: $2 ($4)"
  elif [ "$3" != skip ] && [ "$(sha256sum "$2" | cut -d' ' -f1)" != "$3" ]; then
    missing="$missing\n  $1: $2 has SHA-256 $(sha256sum "$2" | cut -d' ' -f1), expected $3 ($4)"
  fi
}
need_sha256 ANDROID_JAR "$ANDROID_JAR" "$ANDROID_JAR_SHA256" "fetch it: mkdir -p /tmp/sdk && curl -fL -o /tmp/sdk/p.zip $ANDROID_JAR_URL && echo '$ANDROID_JAR_ZIP_SHA256  /tmp/sdk/p.zip' | sha256sum -c && mkdir -p \"$(dirname "$ANDROID_JAR")\" && unzip -p /tmp/sdk/p.zip android-34/android.jar > \"$ANDROID_JAR\""
for a in $ASSETS; do need_file "asset (ASSET_SOURCE)" "$ASSET_SOURCE/$a"; done
need_sha256 NATIVE_LIB "$NATIVE_LIB" "$NATIVE_LIB_SHA256" "rebuild it as README, Build, says (native/build-native.sh, whisper.cpp at c331e9c); after an intentional rebuild run with NATIVE_LIB_SHA256=<new value> or NATIVE_LIB_SHA256=skip"
if [ ! -f "$ARCORE_AAR" ]; then
  missing="$missing\n  ARCORE_AAR: $ARCORE_AAR (fetch it: mkdir -p \"$(dirname "$ARCORE_AAR")\" && curl -fL -o \"$ARCORE_AAR\" $ARCORE_URL)"
elif [ "$(sha256sum "$ARCORE_AAR" | cut -d' ' -f1)" != "$ARCORE_SHA256" ]; then
  missing="$missing\n  ARCORE_AAR: $ARCORE_AAR has SHA-256 $(sha256sum "$ARCORE_AAR" | cut -d' ' -f1), expected $ARCORE_SHA256"
fi
need_pinned() {
  if [ ! -f "$2" ]; then
    missing="$missing\n  $1: $2 (fetch it: mkdir -p \"$(dirname "$2")\" && curl -fL -o \"$2\" $3)"
  elif [ "$(sha256sum "$2" | cut -d' ' -f1)" != "$4" ]; then
    missing="$missing\n  $1: $2 has SHA-256 $(sha256sum "$2" | cut -d' ' -f1), expected $4"
  fi
}
need_pinned ORT_AAR "$ORT_AAR" "$ORT_URL" "$ORT_SHA256"
need_pinned CUTOUT_MODEL "$CUTOUT_MODEL" "$CUTOUT_URL" "$CUTOUT_SHA256"
command -v unzip >/dev/null || missing="$missing\n  unzip (tool), to unpack ARCORE_AAR and ORT_AAR"
need_file "manifest" "$HERE/AndroidManifest.xml"
need_file "NOTICE" "$HERE/NOTICE"
need_file "LICENSE" "$HERE/LICENSE"
[ -d "$HERE/res" ] || missing="$missing\n  res folder: $HERE/res"
ls "$HERE"/licenses/*.txt >/dev/null 2>&1 || missing="$missing\n  license texts: $HERE/licenses/*.txt"
ls "$HERE"/src/local/pcphone/*.java >/dev/null 2>&1 || missing="$missing\n  sources: $HERE/src/local/pcphone/*.java"
need_exec JAVAC "$JAVAC"
need_exec AAPT2 "$AAPT2"
need_exec AAPT "$AAPT"
need_exec D8 "$D8"
need_exec APKSIGNER "$APKSIGNER"
# build.sh aligns before signing (apksigner v2+ signs the aligned file), so zipalign is required.
need_exec ZIPALIGN "$ZIPALIGN"
if [ ! -f "$KEYSTORE" ]; then
  missing="$missing\n  KEYSTORE: $KEYSTORE (the existing debug keystore is required; a new key would break updates, so none is generated)"
fi
if [ -n "$missing" ]; then
  printf 'MISSING inputs, nothing built:%b\n' "$missing" >&2
  exit 1
fi

# Termux tools run with Termux's own bin first in PATH (d8 and apksigner are wrapper scripts)
# and without the proot's library overrides.
termux() { env -u LD_PRELOAD -u LD_LIBRARY_PATH PATH="$TERMUX_PREFIX/bin:$PATH" "$@"; }

rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/assets" "$OUT/native/lib/arm64-v8a" "$OUT/arcore" "$OUT/ort"
echo "ARCore SDK $ARCORE_AAR sha256=$ARCORE_SHA256"
unzip -q -o "$ARCORE_AAR" classes.jar 'jni/arm64-v8a/*.so' -d "$OUT/arcore"
ARCORE_JAR="$OUT/arcore/classes.jar"
for lib in $ARCORE_LIBS; do cp "$OUT/arcore/jni/arm64-v8a/$lib" "$OUT/native/lib/arm64-v8a/$lib"; done
echo "ONNX Runtime $ORT_AAR sha256=$ORT_SHA256"
unzip -q -o "$ORT_AAR" classes.jar 'jni/arm64-v8a/*.so' -d "$OUT/ort"
ORT_JAR="$OUT/ort/classes.jar"
for lib in $ORT_LIBS; do cp "$OUT/ort/jni/arm64-v8a/$lib" "$OUT/native/lib/arm64-v8a/$lib"; done
echo "cut-out model $CUTOUT_MODEL sha256=$CUTOUT_SHA256"
cp "$CUTOUT_MODEL" "$OUT/assets/u2net.onnx"
# Same flat license names as build.sh
for text in "$HERE"/licenses/*.txt; do cp "$text" "$OUT/assets/license-$(basename "$text")"; done
{ cat "$HERE/NOTICE"; echo; cat "$HERE/LICENSE"; } > "$OUT/assets/license-pc-phone.txt"
for a in $ASSETS; do cp "$ASSET_SOURCE/$a" "$OUT/assets/"; done
BUILD_VERSION=unknown
if git -c safe.directory='*' -C "$HERE" rev-parse --short HEAD >/dev/null 2>&1; then
  BUILD_VERSION=$(git -c safe.directory='*' -C "$HERE" rev-parse --short HEAD)
  if [ -n "$(git -c safe.directory='*' -C "$HERE" status --porcelain)" ]; then
    BUILD_VERSION="$BUILD_VERSION-modified"
  fi
fi
printf '%s\n' "$BUILD_VERSION" > "$OUT/assets/build_version.txt"
# Prebuilt native library, copied (build.sh builds it with native/build-native.sh into the same place)
cp "$NATIVE_LIB" "$OUT/native/lib/arm64-v8a/libpcwhisper.so"

termux "$AAPT2" compile --dir "$HERE/res" -o "$OUT/res.zip"

termux "$AAPT2" link -o "$OUT/base.apk" -I "$ANDROID_JAR" --manifest "$HERE/AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 34 -A "$OUT/assets" -0 bin -0 wav -0 onnx "$OUT/res.zip"

"$JAVAC" --release 8 -Xlint:-options -d "$OUT/classes" -cp "$ANDROID_JAR:$ARCORE_JAR:$ORT_JAR" "$HERE"/src/local/pcphone/*.java

ls "$OUT"/classes/local/pcphone/*.class > "$OUT/d8-classes.txt"
echo "$ARCORE_JAR" >> "$OUT/d8-classes.txt"
echo "$ORT_JAR" >> "$OUT/d8-classes.txt"
termux "$D8" --min-api 26 --lib "$ANDROID_JAR" --output "$OUT/dex" "@$OUT/d8-classes.txt"

cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && termux "$AAPT" add "$OUT/unsigned.apk" classes.dex)
(cd "$OUT/native" && termux "$AAPT" add "$OUT/unsigned.apk" lib/arm64-v8a/libpcwhisper.so)
for lib in $ARCORE_LIBS $ORT_LIBS; do (cd "$OUT/native" && termux "$AAPT" add "$OUT/unsigned.apk" "lib/arm64-v8a/$lib"); done

termux "$ZIPALIGN" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

termux "$APKSIGNER" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android --out "$OUT/pcphone.apk" "$OUT/aligned.apk"

echo "BUILT $OUT/pcphone.apk ($BUILD_VERSION)"
