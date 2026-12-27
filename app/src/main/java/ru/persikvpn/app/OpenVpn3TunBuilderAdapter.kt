package ru.persikvpn.app

import android.net.VpnService
import android.os.ParcelFileDescriptor

/**
 * Android side of the OpenVPN 3 TunBuilder bridge.
 *
 * OpenVPN 3 calls these operations while negotiating a session. This adapter only
 * creates/configures Android's TUN interface; it does not claim that a VPN is
 * connected. The native OpenVPN transport must own the detached fd and move
 * packets through the encrypted OpenVPN session before the UI can report CONNECTED.
 */
internal class OpenVpn3TunBuilderAdapter(
    private val vpnService: VpnService
) {
    private var builder: VpnService.Builder? = null
    private var detachedTunFd: Int = -1

    @Synchronized
    fun begin(sessionName: String): Boolean = runCatching {
        check(builder == null) { "TUN builder session already started" }
        builder = VpnService.Builder().setSession(
            sessionName.takeIf { it.isNotBlank() } ?: "Персик VPN"
        )
        true
    }.getOrDefault(false)

    @Synchronized
    fun addAddress(address: String, prefixLength: Int): Boolean = runCatching {
        require(prefixLength in 0..if (address.contains(':')) 128 else 32)
        (builder ?: error("TUN builder is not initialized"))
            .addAddress(address, prefixLength)
        true
    }.getOrDefault(false)

    @Synchronized
    fun addRoute(address: String, prefixLength: Int): Boolean = runCatching {
        require(prefixLength in 0..if (address.contains(':')) 128 else 32)
        (builder ?: error("TUN builder is not initialized"))
            .addRoute(address, prefixLength)
        true
    }.getOrDefault(false)

    @Synchronized
    fun addDnsServer(address: String): Boolean = runCatching {
        (builder ?: error("TUN builder is not initialized"))
            .addDnsServer(address)
        true
    }.getOrDefault(false)

    @Synchronized
    fun setMtu(mtu: Int): Boolean = runCatching {
        require(mtu in 576..9000)
        (builder ?: error("TUN builder is not initialized")).setMtu(mtu)
        true
    }.getOrDefault(false)

    /**
     * Establishes the Android TUN and transfers fd ownership to native code.
     * The native OpenVPN core must close this fd when its tunnel is torn down.
     */
    @Synchronized
    fun establish(): Int {
        check(detachedTunFd == -1) { "TUN fd has already been detached" }
        val pfd: ParcelFileDescriptor =
            (builder ?: error("TUN builder is not initialized")).establish()
                ?: error("Android refused to establish the VPN interface")
        detachedTunFd = pfd.detachFd()
        builder = null
        return detachedTunFd
    }

    /** Must be called by OpenVPN 3 for every transport socket it creates. */
    fun protectSocket(fd: Int): Boolean = vpnService.protect(fd)

    /**
     * Native code owns and closes a detached fd. This method only resets the
     * Kotlin-side session marker after native teardown has completed.
     */
    @Synchronized
    fun onNativeTeardown() {
        detachedTunFd = -1
        builder = null
    }
}
