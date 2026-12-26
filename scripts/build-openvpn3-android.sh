#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
HOST_TAG="linux-x86_64"
NDK_BIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST_TAG/bin"
ANDROID_CC="$NDK_BIN/aarch64-linux-android26-clang"
ANDROID_CXX="$NDK_BIN/aarch64-linux-android26-clang++"
test -x "$ANDROID_CC"
test -x "$ANDROID_CXX"
: "${ANDROID_NDK_HOME:?`ANDROID_NDK_HOME` must point to the installed Android NDK}"
: "${VCPKG_ROOT:?`VCPKG_ROOT` must point to a vcpkg checkout}"

cmake -S "$ROOT/app/src/main/cpp" -B "$ROOT/build/openvpn3-android" \
  -DCMAKE_TOOLCHAIN_FILE="$VCPKG_ROOT/scripts/buildsystems/vcpkg.cmake" \
  -DVCPKG_CHAINLOAD_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DCMAKE_SYSTEM_NAME=Android \
  -DCMAKE_C_COMPILER="$ANDROID_CC" \
  -DCMAKE_CXX_COMPILER="$ANDROID_CXX" \
  -DCMAKE_ANDROID_NDK="$ANDROID_NDK_HOME" \
  -DCMAKE_ANDROID_ARCH_ABI=arm64-v8a \
  -DCMAKE_ANDROID_API=26 \
  -DVCPKG_TARGET_TRIPLET=arm64-android \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-26 \
  -DANDROID_NDK="$ANDROID_NDK_HOME" \
  -DCMAKE_BUILD_TYPE=Release

cmake --build "$ROOT/build/openvpn3-android" --target persik_openvpn3 --parallel 2

mkdir -p "$ROOT/app/src/main/jniLibs/arm64-v8a"
cp "$ROOT/build/openvpn3-android/libpersik_openvpn3.so" \
   "$ROOT/app/src/main/jniLibs/arm64-v8a/libpersik_openvpn3.so"

mkdir -p "$ROOT/app/src/main/java/ru/persikvpn/openvpn3"
cp "$ROOT/build/openvpn3-android/swig/"*.java \
   "$ROOT/app/src/main/java/ru/persikvpn/openvpn3/"

test -s "$ROOT/app/src/main/jniLibs/arm64-v8a/libpersik_openvpn3.so"
test -s "$ROOT/app/src/main/java/ru/persikvpn/openvpn3/ClientAPI_OpenVPNClient.java"
echo "OpenVPN 3 native core packaged for arm64-v8a."
