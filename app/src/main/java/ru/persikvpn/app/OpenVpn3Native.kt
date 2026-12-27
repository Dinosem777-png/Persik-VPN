package ru.persikvpn.app

/**
 * Runtime smoke-test entry point for the embedded OpenVPN 3 native library.
 *
 * This only verifies that the native library is packaged and loadable. It does
 * not start a VPN session; the Android VpnService/TunBuilder bridge is a
 * separate implementation stage.
 */
internal object OpenVpn3Native {
    init {
        System.loadLibrary("persik_openvpn3")
    }

    external fun nativeCoreVersion(): String
}
