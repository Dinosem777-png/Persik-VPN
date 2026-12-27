#include <jni.h>
#include <string>

#include "ovpncli.hpp"

extern "C"
JNIEXPORT jstring JNICALL
Java_ru_persikvpn_app_OpenVpn3Native_nativeCoreVersion(JNIEnv *env, jobject /* thiz */) {
    // Ask the linked OpenVPN 3 Client API for its platform and copyright
    // metadata. This verifies a real symbol from the core is callable through
    // JNI; it does not start a VPN session.
    const std::string info =
        openvpn::ClientAPI::OpenVPNClientHelper::platform() + " | " +
        openvpn::ClientAPI::OpenVPNClientHelper::copyright();
    return env->NewStringUTF(info.c_str());
}
