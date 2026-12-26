#!/usr/bin/env bash
set -euo pipefail

: "${ANDROID_NDK_HOME:?ANDROID_NDK_HOME must point to an installed Android NDK}"
HOST_TAG="linux-x86_64"
TOOLCHAIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST_TAG"
CLANG="$TOOLCHAIN/bin/clang++"

if [[ ! -x "$CLANG" ]]; then
  echo "Android NDK clang++ not found: $CLANG" >&2
  exit 1
fi

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT
cat > "$TMP_DIR/ndk_probe.cpp" <<'CPP'
#include <jni.h>
#include <android/log.h>
#if __cplusplus < 202002L
#error "OpenVPN 3 build requires C++20"
#endif
static_assert(sizeof(void*) == 8, "Expected 64-bit Android ABI");
extern "C" JNIEXPORT jint JNICALL
Java_ru_persikvpn_app_NativeBuildProbe_version(JNIEnv*, jclass) {
    __android_log_print(ANDROID_LOG_INFO, "PersikVPN", "Android NDK C++20 toolchain ready");
    return __cplusplus;
}
CPP

"$CLANG" --target=aarch64-linux-android26 -std=c++20 -fsyntax-only \
  -I"$TOOLCHAIN/sysroot/usr/include" "$TMP_DIR/ndk_probe.cpp"
echo "Android NDK preflight passed: arm64-v8a, API 26, C++20, JNI headers."
