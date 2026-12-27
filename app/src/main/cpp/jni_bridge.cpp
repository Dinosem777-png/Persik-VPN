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

extern "C"
JNIEXPORT jstring JNICALL
Java_ru_persikvpn_app_OpenVpn3Native_nativeValidateProfile(
    JNIEnv *env, jobject /* thiz */, jstring profile) {
    if (profile == nullptr) {
        return env->NewStringUTF("ERROR: Пустой профиль");
    }

    const char *profile_chars = env->GetStringUTFChars(profile, nullptr);
    if (profile_chars == nullptr) {
        return env->NewStringUTF("ERROR: Не удалось прочитать профиль");
    }

    std::string content(profile_chars);
    env->ReleaseStringUTFChars(profile, profile_chars);

    if (content.empty()) {
        return env->NewStringUTF("ERROR: Пустой профиль");
    }
    if (content.size() > static_cast<size_t>(openvpn::ClientAPI::OpenVPNClientHelper::max_profile_size())) {
        return env->NewStringUTF("ERROR: Профиль слишком большой");
    }

    openvpn::ClientAPI::Config config;
    config.content = content;

    openvpn::ClientAPI::OpenVPNClientHelper helper;
    const openvpn::ClientAPI::EvalConfig result = helper.eval_config(config);
    if (result.error) {
        std::string message = result.message.empty() ? "Профиль не прошёл проверку" : result.message;
        if (message.size() > 200) {
            message.resize(200);
        }
        return env->NewStringUTF(("ERROR: " + message).c_str());
    }

    std::string summary = "OK: Профиль распознан";
    if (!result.remoteHost.empty()) {
        summary += " | " + result.remoteHost;
    }
    if (!result.remotePort.empty()) {
        summary += ":" + result.remotePort;
    }
    if (!result.remoteProto.empty()) {
        summary += " (" + result.remoteProto + ")";
    }
    return env->NewStringUTF(summary.c_str());
}
