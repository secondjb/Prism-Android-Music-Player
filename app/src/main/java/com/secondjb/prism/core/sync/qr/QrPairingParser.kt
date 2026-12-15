package com.secondjb.prism.core.sync.qr

import com.secondjb.prism.core.sync.transport.ConnectionEndpoint
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class QrPairingResult(
    val endpoint: ConnectionEndpoint,
    val peerName: String
)

object QrPairingParser {

    /**
     * Parses a pairing payload into a ConnectionEndpoint.
     * Supports:
     * 1. URI format: prism://pair?host=192.168.1.50&port=8765&token=123456&name=WindowsPC&deviceId=...
     * 2. Host:Port format: 192.168.1.50:8765:123456
     */
    fun parse(rawCode: String): Result<QrPairingResult> = runCatching {
        val trimmed = rawCode.trim()

        if (trimmed.startsWith("prism://pair", ignoreCase = true)) {
            val uri = URI(trimmed)
            val rawQuery = uri.rawQuery ?: uri.query ?: ""
            val queryParams = rawQuery.split("&")
                .filter { it.isNotBlank() }
                .associate { pair ->
                    val parts = pair.split("=", limit = 2)
                    val key = decodeParam(parts[0])
                    val value = decodeParam(parts.getOrNull(1) ?: "")
                    key to value
                }

            val host = queryParams["host"] ?: queryParams["ip"] ?: throw IllegalArgumentException("Missing host in QR code")
            val port = queryParams["port"]?.toIntOrNull() ?: 8765
            val token = queryParams["token"]?.takeIf { it.isNotBlank() }
            val fp = queryParams["fp"] ?: queryParams["fingerprint"]
            val deviceId = (queryParams["deviceId"] ?: queryParams["device_id"] ?: queryParams["id"])?.takeIf { it.isNotBlank() }
            val name = queryParams["name"]?.takeIf { it.isNotBlank() } ?: "Prism Desktop"

            QrPairingResult(
                endpoint = ConnectionEndpoint(
                    host = host,
                    port = port,
                    authToken = token,
                    fingerprint = fp,
                    deviceId = deviceId
                ),
                peerName = name
            )
        } else if (trimmed.contains(":")) {
            val parts = trimmed.split(":")
            val host = parts[0]
            val port = parts.getOrNull(1)?.toIntOrNull() ?: 8765
            val token = parts.getOrNull(2)
            QrPairingResult(
                endpoint = ConnectionEndpoint(
                    host = host,
                    port = port,
                    authToken = token
                ),
                peerName = "Prism Desktop"
            )
        } else {
            throw IllegalArgumentException("Unsupported pairing format: $rawCode")
        }
    }

    private fun decodeParam(raw: String): String = try {
        URLDecoder.decode(raw, StandardCharsets.UTF_8.name())
    } catch (_: Exception) {
        raw
    }
}
