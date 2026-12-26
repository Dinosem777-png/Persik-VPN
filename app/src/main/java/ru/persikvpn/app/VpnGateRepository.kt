package ru.persikvpn.app

import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import java.io.File

/**
 * Read-only client for the official VPN Gate public server CSV API.
 * This class only discovers relays and their OpenVPN profiles; it does not
 * establish a VPN tunnel or route traffic through the Aéza WireGuard server.
 */
data class VpnGateServer(
    val hostName: String,
    val ip: String,
    val score: Long,
    val pingMs: Long,
    val speedBytesPerSecond: Long,
    val country: String,
    val countryCode: String,
    val sessions: Int,
    val uptimeSeconds: Long,
    val logPolicy: String,
    val operator: String,
    val message: String,
    val openVpnConfig: String
) {
    val speedMbps: Double
        get() = speedBytesPerSecond * 8.0 / 1_000_000.0

    /** Estimated quality score, not a live speed test. */
    val qualityScore: Int
        get() {
            val ping = when {
                pingMs <= 0 -> 0
                pingMs <= 80 -> 35
                pingMs <= 150 -> 28
                pingMs <= 250 -> 20
                pingMs <= 500 -> 10
                else -> 3
            }
            val speed = when {
                speedMbps >= 100 -> 30
                speedMbps >= 50 -> 25
                speedMbps >= 20 -> 20
                speedMbps >= 5 -> 12
                speedMbps > 0 -> 5
                else -> 0
            }
            val uptime = (uptimeSeconds / 86400L).coerceIn(0L, 30L).toInt()
            val load = when {
                sessions <= 30 -> 10
                sessions <= 60 -> 4
                else -> 1
            }
            return ping + speed + uptime + load + (score.coerceAtLeast(0L) / 100_000L).coerceIn(0L, 10L).toInt()
        }
}

object VpnGateRepository {
    private const val API_URL = "https://www.vpngate.net/api/iphone/"
    @Volatile private var memoryCache: List<VpnGateServer> = emptyList()
    @Volatile private var lastCsv: String = ""

    fun loadCachedServers(cacheFile: File? = null): List<VpnGateServer> {
        if (memoryCache.isNotEmpty()) return memoryCache
        if (cacheFile?.exists() == true) {
            try {
                val cached = parseCsv(cacheFile.readText(Charsets.UTF_8))
                if (cached.isNotEmpty()) memoryCache = cached
            } catch (_: Exception) { }
        }
        return memoryCache
    }

    fun loadServers(cacheFile: File? = null): List<VpnGateServer> {
        if (memoryCache.isNotEmpty()) return memoryCache
        if (cacheFile?.exists() == true) {
            try {
                val cached = parseCsv(cacheFile.readText(Charsets.UTF_8))
                if (cached.isNotEmpty()) memoryCache = cached
            } catch (_: Exception) { }
        }
        return try {
            val fresh = fetchServers()
            if (fresh.isNotEmpty()) {
                memoryCache = fresh
                if (cacheFile != null) {
                    try { cacheFile.writeText(lastCsv, Charsets.UTF_8) } catch (_: Exception) { }
                }
            }
            fresh.ifEmpty { memoryCache }
        } catch (e: Exception) {
            if (memoryCache.isNotEmpty()) memoryCache else throw e
        }
    }

    fun refreshServers(cacheFile: File? = null): List<VpnGateServer> {
        val fresh = fetchServers()
        if (fresh.isNotEmpty()) {
            memoryCache = fresh
            if (cacheFile != null) {
                try { cacheFile.writeText(lastCsv, Charsets.UTF_8) } catch (_: Exception) { }
            }
        }
        return fresh
    }

    private fun fetchServers(): List<VpnGateServer> {

    /**
     * Fetches the current public relay list. Call from Dispatchers.IO.
     * VPN Gate's first line is a marker, the second is the CSV header.
     */
    fun loadServers(): List<VpnGateServer> {
        val connection = (URL(API_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", "PersikVPN-Android")
            setRequestProperty("Accept", "text/csv")
        }

        val csv = try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("VPN Gate HTTP $code")
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }

        lastCsv = csv
        return parseCsv(csv)
    }

    private fun parseCsv(csv: String): List<VpnGateServer> {
        val lines = csv.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.size < 3 || !lines[0].startsWith("*vpn_servers")) {
            throw IllegalStateException("Неожиданный формат списка VPN Gate")
        }

        return lines.drop(2).mapNotNull { line ->
            try {
                val fields = parseCsvLine(line)
                if (fields.size < 15) return@mapNotNull null

                val configBase64 = fields[14].trim()
                if (configBase64.isEmpty()) return@mapNotNull null

                val config = String(
                    Base64.decode(configBase64, Base64.DEFAULT),
                    Charsets.UTF_8
                )
                if (!config.contains("client") || !config.contains("remote")) {
                    return@mapNotNull null
                }

                VpnGateServer(
                    hostName = fields[0],
                    ip = fields[1],
                    score = fields[2].toLongOrNull() ?: 0L,
                    pingMs = fields[3].toLongOrNull() ?: -1L,
                    speedBytesPerSecond = fields[4].toLongOrNull() ?: 0L,
                    country = fields[5],
                    countryCode = fields[6],
                    sessions = fields[7].toIntOrNull() ?: 0,
                    uptimeSeconds = fields[8].toLongOrNull() ?: 0L,
                    logPolicy = fields[11],
                    operator = fields[12],
                    message = fields[13],
                    openVpnConfig = config
                )
            } catch (_: Exception) {
                null
            }
        }.distinctBy { it.ip + ":" + it.hostName }
            .sortedWith(
                compareByDescending<VpnGateServer> { it.qualityScore }
                    .thenBy { if (it.pingMs > 0) it.pingMs else Long.MAX_VALUE }
                    .thenByDescending { it.speedBytesPerSecond }
            )
    }

    /** Minimal RFC-4180-style CSV row parser, including quoted commas and quotes. */
    private fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var index = 0

        while (index < line.length) {
            val char = line[index]
            when {
                char == '"' && quoted && index + 1 < line.length && line[index + 1] == '"' -> {
                    field.append('"')
                    index++
                }
                char == '"' -> quoted = !quoted
                char == ',' && !quoted -> {
                    result += field.toString()
                    field.setLength(0)
                }
                else -> field.append(char)
            }
            index++
        }
        result += field.toString()
        return result
    }
}
