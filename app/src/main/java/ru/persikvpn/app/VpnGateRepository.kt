package ru.persikvpn.app

import android.util.Base64
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Read-only client for the official VPN Gate public server CSV API.
 * This class only discovers relays and their OpenVPN profiles.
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
            val scoreBonus = (score.coerceAtLeast(0L) / 100_000L).coerceIn(0L, 10L).toInt()
            return ping + speed + uptime + load + scoreBonus
        }
}

object VpnGateRepository {
    // VPN Gate may be unreachable on some mobile networks. Try independent HTTPS mirrors first.
    private val API_URLS = listOf(
        "https://cdn.jsdelivr.net/gh/AbolDev/vpngate-mirror@main/vpngate.csv",
        "https://raw.githubusercontent.com/AbolDev/vpngate-mirror/main/vpngate.csv",
        "https://www.vpngate.net/api/iphone/"
    )
    @Volatile private var memoryCache: List<VpnGateServer> = emptyList()
    @Volatile private var lastCsv: String = ""

    /** Read previously cached relays without waiting for the network. */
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

    /** Fetches fresh relays, but returns cached entries if the API is unavailable. */
    fun loadServers(cacheFile: File? = null): List<VpnGateServer> {
        val cached = loadCachedServers(cacheFile)
        return try {
            val fresh = fetchServers()
            if (fresh.isNotEmpty()) {
                memoryCache = fresh
                saveCache(cacheFile)
                fresh
            } else cached
        } catch (e: Exception) {
            if (cached.isNotEmpty()) cached else throw e
        }
    }

    /** Explicit refresh: try mirrors and keep the last known-good cache on network failure. */
    fun refreshServers(cacheFile: File? = null): List<VpnGateServer> {
        val cached = loadCachedServers(cacheFile)
        return try {
            val fresh = fetchServers()
            if (fresh.isNotEmpty()) {
                memoryCache = fresh
                saveCache(cacheFile)
                fresh
            } else cached
        } catch (e: Exception) {
            if (cached.isNotEmpty()) cached else throw e
        }
    }

    private fun saveCache(cacheFile: File?) {
        if (cacheFile != null && lastCsv.isNotBlank()) {
            try { cacheFile.writeText(lastCsv, Charsets.UTF_8) } catch (_: Exception) { }
        }
    }

    private fun fetchServers(): List<VpnGateServer> {
        val failures = mutableListOf<String>()
        for (apiUrl in API_URLS) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 4_000
                    readTimeout = 7_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "PersikVPN-Android")
                    setRequestProperty("Accept", "text/csv")
                    setRequestProperty("Cache-Control", "no-cache")
                }
                val code = connection.responseCode
                if (code !in 200..299) throw IllegalStateException("HTTP $code")
                val csv = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val parsed = parseCsv(csv)
                if (parsed.isEmpty()) throw IllegalStateException("В источнике нет подходящих серверов")
                lastCsv = csv
                return parsed
            } catch (e: Exception) {
                failures += "${URL(apiUrl).host}: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                connection?.disconnect()
            }
        }
        throw IllegalStateException("Не удалось загрузить список ни из одного источника. " + failures.joinToString(" | "))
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
                val config = String(Base64.decode(configBase64, Base64.DEFAULT), Charsets.UTF_8)
                if (!config.contains("client") || !config.contains("remote")) return@mapNotNull null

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

    /** Minimal CSV parser supporting quoted commas and escaped quotes. */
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
