package ru.persikvpn.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Handler
import android.os.Looper
import android.content.pm.ServiceInfo
import java.util.concurrent.atomic.AtomicBoolean
import ru.persikvpn.openvpn3.*
import java.util.concurrent.Executors
import java.net.InetAddress

/**
 * Native OpenVPN 3 runner. The OpenVPN client owns the detached TUN fd after
 * tun_builder_establish() returns it. All blocking client work runs off main.
 */
class OpenVpn3Service : VpnService() {
    companion object {
        const val ACTION_START = "ru.persikvpn.app.openvpn.START"
        const val ACTION_STOP = "ru.persikvpn.app.openvpn.STOP"
        const val ACTION_STATUS = "ru.persikvpn.app.openvpn.STATUS"
        const val EXTRA_PROFILE = "profile"
        const val EXTRA_STATUS = "status"
        private const val CHANNEL_ID = "persik_vpn_connection"
        private const val NOTIFICATION_ID = 7301

        fun start(context: android.content.Context, profile: String) {
            val intent = Intent(context, OpenVpn3Service::class.java)
                .setAction(ACTION_START).putExtra(EXTRA_PROFILE, profile)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun stop(context: android.content.Context) {
            context.startService(Intent(context, OpenVpn3Service::class.java).setAction(ACTION_STOP))
        }
    }

    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var client: ClientAPI_OpenVPNClient? = null
    @Volatile private var builder: Builder? = null
    @Volatile private var remoteHost: String = ""
    @Volatile private var tunFd: Int = -1
    @Volatile private var lastConnectionError: String = ""
    @Volatile private var lastDiagnostic: String = ""
    @Volatile private var lastStage: String = "Ожидание первого события OpenVPN"
    @Volatile private var lastLogLine: String = ""

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                publish("ОТКЛЮЧАЕМСЯ")
                client?.stop()
                stopSelf()
            }
            ACTION_START -> {
                val profile = intent.getStringExtra(EXTRA_PROFILE)
                if (profile.isNullOrBlank()) {
                    publish("ОШИБКА: пустой профиль")
                    stopSelf()
                } else {
                    startForegroundCompat()
                    publish("ПОДКЛЮЧАЕМСЯ…")
                    executor.execute { runClient(profile) }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun runClient(profile: String) {
        try {
            lastConnectionError = ""
            lastDiagnostic = ""
            lastStage = "Запуск OpenVPN 3"
            lastLogLine = ""
            System.loadLibrary("persik_openvpn3")
            val connectedFlag = AtomicBoolean(false)
            val vpnClient = object : ClientAPI_OpenVPNClient() {
                override fun tun_builder_new(): Boolean {
                    builder = Builder().setSession("Персик VPN")
                    return true
                }

                override fun tun_builder_set_layer(layer: Int): Boolean = layer == 0 || layer == 3

                override fun tun_builder_set_remote_address(address: String, ipv6: Boolean): Boolean {
                    remoteHost = address
                    return true
                }

                override fun tun_builder_add_address(address: String, prefixLength: Int, gateway: String, ipv6: Boolean, net30: Boolean): Boolean {
                    return try {
                        builder?.addAddress(address, prefixLength) != null
                    } catch (_: Exception) { false }
                }

                override fun tun_builder_set_route_metric_default(metric: Int): Boolean = true

                override fun tun_builder_reroute_gw(ipv4: Boolean, ipv6: Boolean, flags: Long): Boolean {
                    return try {
                        val b = builder ?: return false
                        if (ipv4) b.addRoute("0.0.0.0", 0)
                        if (ipv6) b.addRoute("::", 0)
                        true
                    } catch (_: Exception) { false }
                }

                override fun tun_builder_add_route(address: String, prefixLength: Int, metric: Int, ipv6: Boolean): Boolean {
                    return try { builder?.addRoute(address, prefixLength) != null }
                    catch (_: Exception) { false }
                }

                override fun tun_builder_exclude_route(address: String, prefixLength: Int, metric: Int, ipv6: Boolean): Boolean {
                    return try {
                        if (Build.VERSION.SDK_INT >= 33) {
                            builder?.excludeRoute(android.net.IpPrefix(InetAddress.getByName(address), prefixLength))
                        }
                        true
                    } catch (_: Exception) { false }
                }

                override fun tun_builder_set_dns_options(dns: DnsOptions): Boolean {
                    return try {
                        val b = builder ?: return false
                        val servers = dns.servers
                        // SWIG exposes std::map as DnsOptions_ServersMap, not java.util.Map.
                        // DNS priorities are integer keys; inspect the supported range.
                        for (priority in 0..32) {
                            val server = servers.get(priority) ?: continue
                            val addresses = server.addresses
                            for (i in 0 until addresses.size) {
                                val address = addresses.get(i).address
                                if (address.isNotBlank()) {
                                    b.addDnsServer(InetAddress.getByName(address))
                                }
                            }
                        }
                        true
                    } catch (_: Exception) { false }
                }

                override fun tun_builder_set_mtu(mtu: Int): Boolean {
                    return try { builder?.setMtu(mtu.coerceIn(576, 9000)) != null }
                    catch (_: Exception) { false }
                }

                override fun tun_builder_set_session_name(name: String): Boolean {
                    return try { builder?.setSession(name.ifBlank { "Персик VPN" }) != null }
                    catch (_: Exception) { false }
                }

                override fun tun_builder_set_allow_family(af: Int, allow: Boolean): Boolean = true
                override fun tun_builder_set_allow_local_dns(allow: Boolean): Boolean = true
                override fun tun_builder_persist(): Boolean = false

                override fun tun_builder_establish(): Int {
                    return try {
                        val pfd = (builder ?: return -1).establish() ?: return -1
                        tunFd = pfd.detachFd()
                        tunFd
                    } catch (_: Exception) { -1 }
                }

                override fun tun_builder_teardown(disconnect: Boolean) {
                    builder = null
                    tunFd = -1
                }

                override fun socket_protect(socket: Int, remote: String, ipv6: Boolean): Boolean {
                    val protected = try { protect(socket) } catch (e: Exception) {
                        android.util.Log.e("PersikOpenVPN", "socket protect exception remote=$remote fd=$socket", e)
                        false
                    }
                    android.util.Log.i("PersikOpenVPN", "socket_protect remote=$remote ipv6=$ipv6 fd=$socket result=$protected")
                    if (!protected) publish("ОШИБКА VPN: Android не смог защитить сетевой сокет")
                    return protected
                }

                override fun pause_on_connection_timeout(): Boolean = true

                override fun event(event: ClientAPI_Event) {
                    lastStage = "${event.name}: ${event.info}".take(220)
                    android.util.Log.i("PersikOpenVPN", "event name=${event.name} error=${event.error} fatal=${event.fatal} info=${event.info}")
                    when (event.name.uppercase()) {
                        "CONNECTED" -> {
                            connectedFlag.set(true)
                            publish("ПОДКЛЮЧЕНО")
                        }
                        "CONNECTING" -> publish("СОЕДИНЯЕМСЯ С СЕРВЕРОМ…")
                        "RESOLVE" -> publish("ПОИСК АДРЕСА СЕРВЕРА…")
                        "WAIT" -> publish("ОЖИДАЕМ ОТВЕТА СЕРВЕРА…")
                        "DISCONNECTED" -> {
                            connectedFlag.set(false)
                            publish("ОТКЛЮЧЕНО")
                        }
                        "CONNECTION_TIMEOUT" -> publish("ТАЙМ-АУТ: сервер не ответил")
                        else -> if (event.error) {
                            lastDiagnostic = (event.info.ifBlank { event.name }).take(220)
                            lastConnectionError = "ОШИБКА VPN: " + lastDiagnostic
                            publish(lastConnectionError)
                            if (event.fatal) client?.stop()
                        }
                    }
                }

                override fun log(info: ClientAPI_LogInfo) {
                    val line = info.text
                    if (line.isNotBlank()) lastLogLine = line.trim().takeLast(220)
                    android.util.Log.i("PersikOpenVPN", line)
                    if (line.contains("error", true) || line.contains("failed", true) ||
                        line.contains("TLS", true) || line.contains("transport", true) ||
                        line.contains("AUTH", true) || line.contains("TCP", true)) {
                        lastDiagnostic = line.trim().takeLast(260)
                    }
                    when {
                        line.contains("Contacting", ignoreCase = true) -> publish("ПОИСК СЕРВЕРА…")
                        line.contains("Connecting to", ignoreCase = true) -> publish("СВЯЗЬ С СЕРВЕРОМ…")
                        line.contains("Peer Connection Initiated", ignoreCase = true) -> publish("ПРОВЕРКА VPN-ТУННЕЛЯ…")
                    }
                }

                override fun external_pki_cert_request(request: ClientAPI_ExternalPKICertRequest) {}
                override fun external_pki_sign_request(request: ClientAPI_ExternalPKISignRequest) {}
            }
            client = vpnClient

            // Volunteer relays often disappear. Bound retries so the UI cannot
            // remain in an endless reconnect loop; the user can choose another relay.
            val boundedProfile = profile.lineSequence()
                .filterNot {
                    val line = it.trim().lowercase()
                    line.startsWith("connect-retry ") ||
                    line.startsWith("connect-retry-max ") ||
                    line.startsWith("connect-timeout ") ||
                    line.startsWith("server-poll-timeout ") ||
                    line.startsWith("resolv-retry ")
                }
                .joinToString("\n") + "\nresolv-retry 3\nconnect-timeout 8\nconnect-retry 2 3\nconnect-retry-max 2\nserver-poll-timeout 12\n"
            val config = ClientAPI_Config().apply { content = boundedProfile }
            val evaluated = vpnClient.eval_config(config)
            if (evaluated.error) throw IllegalArgumentException(evaluated.message.ifBlank { "Профиль OpenVPN не прошёл проверку" })

            // Do not leave the UI spinning forever when a volunteer relay is dead.
            // Stop the OpenVPN client after 35 seconds unless the tunnel reached CONNECTED.
            val mainHandler = Handler(Looper.getMainLooper())
            val timeoutTask = Runnable {
                if (!connectedFlag.get() && client === vpnClient) {
                    val details = listOfNotNull(
                        lastStage.takeIf { it.isNotBlank() },
                        lastDiagnostic.takeIf { it.isNotBlank() },
                        lastLogLine.takeIf { it.isNotBlank() }
                    ).distinct().joinToString(" | ").take(600)
                    val detail = if (details.isNotBlank()) " Диагностика: $details" else " OpenVPN не сообщил этап подключения."
                    lastConnectionError = "ТАЙМ-АУТ: нет соединения за 35 секунд.$detail"
                    android.util.Log.e("PersikOpenVPN", lastConnectionError)
                    publish(lastConnectionError)
                    vpnClient.stop()
                }
            }
            mainHandler.postDelayed(timeoutTask, 35_000L)
            val result = vpnClient.connect()
            mainHandler.removeCallbacks(timeoutTask)
            if (lastConnectionError.isNotBlank()) publish(lastConnectionError)
            else if (result.error) publish("ОШИБКА VPN: " + result.message)
            else publish("ОТКЛЮЧЕНО")
        } catch (e: Exception) {
            publish("ОШИБКА VPN: " + (e.message ?: "не удалось запустить OpenVPN 3"))
        } finally {
            client = null
            builder = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun publish(value: String) {
        val intent = Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_STATUS, value)
        sendBroadcast(intent)
        updateNotification(value)
    }

    private fun startForegroundCompat() {
        createChannel()
        val notification = buildNotification("ПОДКЛЮЧАЕМСЯ…")
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(value: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) createChannel()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
            .notify(NOTIFICATION_ID, buildNotification(value))
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Подключение Персик VPN", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(value: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.persik_icon).setContentTitle("Персик VPN")
                .setContentText(value).setContentIntent(open).setOngoing(value != "ОТКЛЮЧЕНО")
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this).setSmallIcon(R.drawable.persik_icon)
                .setContentTitle("Персик VPN").setContentText(value).setContentIntent(open)
                .setOngoing(value != "ОТКЛЮЧЕНО").build()
        }
    }

    override fun onRevoke() {
        client?.stop()
        publish("ОТКЛЮЧЕНО")
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        client?.stop()
        executor.shutdownNow()
        super.onDestroy()
    }
}
