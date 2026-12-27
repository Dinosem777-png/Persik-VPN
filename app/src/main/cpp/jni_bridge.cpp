#include <jni.h>
#include <string>

#include "ovpncli.hpp"

extern "C"
JNIEXPORT jstring JNICALL
Java_ru_persikvpn_app_OpenVpn3Native_nativeCoreVersion(JNIEnv *env, jobject /* thiz */) {
    // This JNI entry point is a build/runtime smoke test only. It intentionally
    // does not claim that a VPN session can be established yet.
    const std::string version = "OpenVPN 3 core linked";
    return env->NewStringUTF(version.c_str());
}
