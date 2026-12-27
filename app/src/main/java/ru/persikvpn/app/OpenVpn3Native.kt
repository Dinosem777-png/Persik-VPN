package ru.persikvpn.app

/**
 * Runtime entry points for the embedded OpenVPN 3 native library.
 * Profile validation does not start a VPN session.
 */
internal object OpenVpn3Native {
    init {
        System.loadLibrary("persik_openvpn3")
    }

    external fun nativeCoreVersion(): String
    external fun nativeValidateProfile(profile: String): String
}
