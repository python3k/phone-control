#!/usr/bin/env bash
# Needs a whisper.cpp checkout at commit c331e9c, given in WHISPER_SRC.
set -euo pipefail

SDK=C:/Programs/android-sdk
NDK=$SDK/ndk/29.0.14206865
CMAKE_BIN=/c/Programs/android-sdk/cmake/3.22.1/bin
HERE=$(cd "$(dirname "$0")" && pwd)
[ -f "$HERE/../build.local.sh" ] && . "$HERE/../build.local.sh"
OUT=${1:?usage: build-native.sh OUTPUT_DIR}
WHISPER_SRC=${WHISPER_SRC:?set WHISPER_SRC to a whisper.cpp checkout at commit c331e9c}
WORK=$HERE/../build-native

export PATH="$CMAKE_BIN:$PATH"
mkdir -p "$WORK" "$OUT/lib/arm64-v8a"

cmake -G Ninja -S "$HERE" -B "$WORK" \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DCMAKE_MAKE_PROGRAM="$CMAKE_BIN/ninja.exe" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_C_FLAGS_RELEASE=-O3 -DCMAKE_CXX_FLAGS_RELEASE=-O3 \
  -DWHISPER_SRC="$WHISPER_SRC"

cmake --build "$WORK" --target pcwhisper
"$NDK/toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-strip.exe" --strip-unneeded -o "$OUT/lib/arm64-v8a/libpcwhisper.so" "$WORK/libpcwhisper.so"
