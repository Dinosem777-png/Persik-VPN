package ru.persikvpn.app

import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL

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
}

object VpnGateRepository {
    private const val API_URL = "https://www.vpngate.net/api/iphone/"

    /**
     * Fetches the current public relay list. Call from Dispatchers.IO.
     * VPN Gate's first line is a marker, the second is the CSV header.
     */
    fun loadServers(): List<VpnGateServer> {
        val connection = (URL(API_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 20_000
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
            .sortedWith(compareByDescending<VpnGateServer> { it.score })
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
