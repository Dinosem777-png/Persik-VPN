#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
: "${ANDROID_NDK_HOME:?`ANDROID_NDK_HOME` must point to the installed Android NDK}"
: "${VCPKG_ROOT:?`VCPKG_ROOT` must point to a vcpkg checkout}"

cmake -S "$ROOT/app/src/main/cpp" -B "$ROOT/build/openvpn3-android" \
  -DCMAKE_TOOLCHAIN_FILE="$VCPKG_ROOT/scripts/buildsystems/vcpkg.cmake" \
  -DVCPKG_CHAINLOAD_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DVCPKG_TARGET_TRIPLET=arm64-android \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-26 \
  -DANDROID_NDK="$ANDROID_NDK_HOME" \
  -DANDROID_TOOLCHAIN=clang \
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
