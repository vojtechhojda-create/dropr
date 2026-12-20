package com.example.core.crypto

import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Cryptographic helpers for mutual TLS fingerprint pinning, SHA-256 streaming verification,
 * chunk splitting/reassembly (256 KB), and random hotspot/token generation.
 * Never logs keys, tokens, or passphrases.
 */
object TransferCrypto {
    const val CHUNK_SIZE_BYTES: Int = 256 * 1024 // 256 KB per spec
    private const val TOKEN_BYTES = 16 // 128 bits
    private const val PASS_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
    private const val SSID_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val secureRandom = SecureRandom()

    /** Generates a 128-bit URL-safe hex token for one-time browser share links. */
    fun generateOneTimeToken(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        secureRandom.nextBytes(bytes)
        return bytes.toHex()
    }

    /** Generates a random hotspot SSID suffix (never stored or logged). */
    fun generateHotspotSsidSuffix(length: Int = 6): String =
        buildString(length) {
            repeat(length) { append(SSID_ALPHABET[secureRandom.nextInt(SSID_ALPHABET.length)]) }
        }

    /** Generates a strong WPA2 hotspot passphrase (never stored or logged). */
    fun generateHotspotPassword(length: Int = 16): String =
        buildString(length) {
            repeat(length) { append(PASS_ALPHABET[secureRandom.nextInt(PASS_ALPHABET.length)]) }
        }

    fun sha256Hex(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data).toHex()

    fun sha256StreamHex(input: InputStream): Pair<Long, String> {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(CHUNK_SIZE_BYTES)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
            total += read
        }
        return total to digest.digest().toHex()
    }

    /** Splits a stream into fixed chunks (default 256 KB) and reports cumulative bytes. */
    fun copyInChunks(
        input: InputStream,
        output: OutputStream,
        totalBytes: Long,
        chunkSize: Int = CHUNK_SIZE_BYTES,
        isCancelled: () -> Boolean = { false },
        onProgress: (bytesCopied: Long) -> Unit = {},
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(chunkSize)
        var copied = 0L
        while (copied < totalBytes || totalBytes < 0L) {
            if (isCancelled()) break
            val maxRead = if (totalBytes >= 0L) {
                minOf(buffer.size.toLong(), totalBytes - copied).toInt()
            } else {
                buffer.size
            }
            if (maxRead <= 0) break
            val read = input.read(buffer, 0, maxRead)
            if (read <= 0) break
            output.write(buffer, 0, read)
            digest.update(buffer, 0, read)
            copied += read
            onProgress(copied)
        }
        output.flush()
        return digest.digest().toHex()
    }

    fun constantTimeEqualsHex(a: String, b: String): Boolean {
        val normA = a.lowercase().replace(":", "").trim()
        val normB = b.lowercase().replace(":", "").trim()
        if (normA.isEmpty() || normB.isEmpty()) return false
        return MessageDigest.isEqual(
            normA.toByteArray(Charsets.US_ASCII),
            normB.toByteArray(Charsets.US_ASCII),
        )
    }

    /**
     * Builds an X509TrustManager that pins the exact SHA-256 certificate fingerprint(s).
     * Any unrecognized peer certificate throws [CertificateException] before application data.
     */
    fun createPinningTrustManager(allowedFingerprintsHex: Set<String>): X509TrustManager {
        val normalized = allowedFingerprintsHex.map { it.lowercase().replace(":", "").trim() }.toSet()
        return object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                verify(chain)
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                verify(chain)
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

            private fun verify(chain: Array<out X509Certificate>?) {
                val leaf = chain?.firstOrNull()
                    ?: throw CertificateException("Missing peer certificate")
                val actual = sha256Hex(leaf.encoded)
                if (normalized.none { constantTimeEqualsHex(it, actual) }) {
                    throw CertificateException("Peer fingerprint mismatch")
                }
            }
        }
    }

    /**
     * Creates a mutual-TLS [SSLContext] backed by the local Android Keystore entry and a
     * strict fingerprint-pinning TrustManager.
     */
    fun buildMutualTlsContext(
        keyStore: KeyStore,
        allowedFingerprintsHex: Set<String>,
    ): SSLContext {
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(keyStore, null)
        val trustManager = createPinningTrustManager(allowedFingerprintsHex)
        return SSLContext.getInstance("TLSv1.3").apply {
            init(kmf.keyManagers, arrayOf(trustManager), secureRandom)
        }
    }

    /**
     * Permissive TrustManager ONLY for initial one-time pairing handshake where the peer's
     * certificate fingerprint is verified out-of-band via QR or 6-digit confirmation code.
     */
    fun createPairingOnlyTrustManager(onPeerCert: (String) -> Unit): X509TrustManager =
        object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val leaf = chain?.firstOrNull() ?: throw CertificateException("Missing peer cert")
                onPeerCert(sha256Hex(leaf.encoded))
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val leaf = chain?.firstOrNull() ?: throw CertificateException("Missing peer cert")
                onPeerCert(sha256Hex(leaf.encoded))
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

    fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
