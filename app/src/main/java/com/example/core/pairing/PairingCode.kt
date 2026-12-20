package com.example.core.pairing

import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Derives the identical 6-digit verification code on both devices from both public keys
 * and the one-time pairing token. Sorting public keys makes the calculation symmetric.
 */
object PairingCode {
    fun deriveSixDigitCode(
        publicKeyA: ByteArray,
        publicKeyB: ByteArray,
        token: String,
    ): String {
        val (first, second) = if (compareBytes(publicKeyA, publicKeyB) <= 0) {
            publicKeyA to publicKeyB
        } else {
            publicKeyB to publicKeyA
        }
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(first)
        digest.update(byteArrayOf(0x00))
        digest.update(second)
        digest.update(byteArrayOf(0x00))
        digest.update(token.toByteArray(Charsets.UTF_8))
        val hash = digest.digest()
        val value = (
            ((hash[0].toInt() and 0x7F) shl 24) or
                ((hash[1].toInt() and 0xFF) shl 16) or
                ((hash[2].toInt() and 0xFF) shl 8) or
                (hash[3].toInt() and 0xFF)
            ) % 1_000_000
        return "%06d".format(value)
    }

    private fun compareBytes(a: ByteArray, b: ByteArray): Int {
        val len = minOf(a.size, b.size)
        for (i in 0 until len) {
            val cmp = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
            if (cmp != 0) return cmp
        }
        return a.size - b.size
    }
}

/** Encoded payload for QR-based one-time device pairing. */
data class PairingTicket(
    val droprId: String,
    val name: String,
    val token: String,
    val host: String? = null,
    val port: Int? = null,
) {
    fun toUriString(): String {
        val enc = { s: String -> URLEncoder.encode(s, Charsets.UTF_8.name()) }
        val base = StringBuilder("dropr://pair?id=${enc(droprId)}&name=${enc(name)}&tok=${enc(token)}")
        if (!host.isNullOrBlank()) base.append("&host=${enc(host)}")
        if (port != null && port > 0) base.append("&port=$port")
        return base.toString()
    }

    companion object {
        fun parse(uriString: String): PairingTicket? {
            if (!uriString.startsWith("dropr://pair?")) return null
            val params = parseQuery(uriString.substringAfter("?"))
            val id = params["id"]?.takeIf { it.isNotBlank() } ?: return null
            val name = params["name"]?.takeIf { it.isNotBlank() } ?: id
            val token = params["tok"]?.takeIf { it.isNotBlank() } ?: return null
            return PairingTicket(
                droprId = id,
                name = name,
                token = token,
                host = params["host"]?.takeIf { it.isNotBlank() },
                port = params["port"]?.toIntOrNull(),
            )
        }

        private fun parseQuery(query: String): Map<String, String> =
            query.split("&").mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) return@mapNotNull null
                val k = URLDecoder.decode(pair.substring(0, idx), Charsets.UTF_8.name())
                val v = URLDecoder.decode(pair.substring(idx + 1), Charsets.UTF_8.name())
                k to v
            }.toMap()
    }
}

/** Encoded payload for offline LocalOnlyHotspot QR handoff (never persisted or logged). */
data class HotspotTicket(
    val ssid: String,
    val password: String,
    val port: Int,
    val certFingerprintHex: String,
    val token: String,
) {
    fun toUriString(): String {
        val enc = { s: String -> URLEncoder.encode(s, Charsets.UTF_8.name()) }
        return "dropr://hs?s=${enc(ssid)}&p=${enc(password)}&port=$port&fp=${enc(certFingerprintHex)}&tok=${enc(token)}"
    }

    companion object {
        fun parse(uriString: String): HotspotTicket? {
            if (!uriString.startsWith("dropr://hs?")) return null
            val query = uriString.substringAfter("?")
            val params = query.split("&").mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) return@mapNotNull null
                val k = URLDecoder.decode(pair.substring(0, idx), Charsets.UTF_8.name())
                val v = URLDecoder.decode(pair.substring(idx + 1), Charsets.UTF_8.name())
                k to v
            }.toMap()
            val ssid = params["s"]?.takeIf { it.isNotBlank() } ?: return null
            val pass = params["p"]?.takeIf { it.isNotBlank() } ?: return null
            val port = params["port"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            val fp = params["fp"]?.takeIf { it.isNotBlank() } ?: return null
            val tok = params["tok"]?.takeIf { it.isNotBlank() } ?: return null
            return HotspotTicket(ssid, pass, port, fp, tok)
        }
    }
}

/** Pure router parsing either a pairing URI or an offline hotspot URI from QR or clipboard. */
sealed interface ParsedDroprTicket {
    data class Pair(val ticket: PairingTicket) : ParsedDroprTicket
    data class Hotspot(val ticket: HotspotTicket) : ParsedDroprTicket
}

object DroprTicketRouter {
    fun parse(rawInput: String): ParsedDroprTicket? {
        val trimmed = rawInput.trim()
        PairingTicket.parse(trimmed)?.let { return ParsedDroprTicket.Pair(it) }
        HotspotTicket.parse(trimmed)?.let { return ParsedDroprTicket.Hotspot(it) }
        return null
    }
}
