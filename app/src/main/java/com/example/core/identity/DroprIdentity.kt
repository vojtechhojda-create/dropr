package com.example.core.identity

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Pure, testable Dropr ID generator using RFC 4648 Base32 over SHA-256(publicKey). */
object DroprIdGenerator {
    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /** Full SHA-256 fingerprint formatted as lowercase hex (64 chars). */
    fun fullFingerprintHex(publicKeyBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(publicKeyBytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** Shortened 16-char Base32 ID grouped by 4 (e.g. DRP7-K2Q9-M4XA-BC3D). */
    fun formatIdFromPublicKey(publicKeyBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(publicKeyBytes)
        val encoded = encodeBase32(digest).take(16)
        return encoded.chunked(4).joinToString("-")
    }

    fun isValidIdFormat(id: String): Boolean {
        val regex = Regex("^[A-Z2-7]{4}-[A-Z2-7]{4}-[A-Z2-7]{4}-[A-Z2-7]{4}$")
        return regex.matches(id)
    }

    internal fun encodeBase32(data: ByteArray): String {
        if (data.isEmpty()) return ""
        val result = StringBuilder((data.size * 8 + 4) / 5)
        var buffer = 0
        var bitsLeft = 0
        for (byte in data) {
            buffer = (buffer shl 8) or (byte.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                bitsLeft -= 5
                result.append(BASE32_ALPHABET[(buffer ushr bitsLeft) and 0x1F])
            }
        }
        if (bitsLeft > 0) {
            result.append(BASE32_ALPHABET[(buffer shl (5 - bitsLeft)) and 0x1F])
        }
        return result.toString()
    }
}

data class IdentitySnapshot(
    val droprId: String,
    val fullFingerprintHex: String,
    val publicKeyBytes: ByteArray,
    val certificate: X509Certificate,
)

data class DroprIdentityHolder(
    val keystore: DroprKeystoreIdentity,
    val snapshot: IdentitySnapshot,
)

/**
 * Manages the non-exportable EC P-256 keypair inside Android Keystore.
 * Private key never leaves the Keystore hardware/software boundary.
 */
class DroprKeystoreIdentity {
    companion object {
        const val KEY_ALIAS = "dropr_identity_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }

    private fun loadKeyStore(): KeyStore =
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    fun getOrCreateIdentity(): IdentitySnapshot {
        if (android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            return createEphemeralTestIdentity()
        }
        val ks = loadKeyStore()
        val entry = ks.getEntry(KEY_ALIAS, null) as? KeyStore.PrivateKeyEntry
        val cert: X509Certificate
        val pubKey: PublicKey

        if (entry != null && entry.certificate is X509Certificate) {
            cert = entry.certificate as X509Certificate
            pubKey = cert.publicKey
        } else {
            val kpg = KeyPairGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_EC,
                ANDROID_KEYSTORE
            )
            val now = System.currentTimeMillis()
            val notAfter = Date(now + 10L * 365 * 24 * 60 * 60 * 1000)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setCertificateSubject(javax.security.auth.x500.X500Principal("CN=Dropr"))
                .setCertificateSerialNumber(BigInteger(64, SecureRandom()).abs().add(BigInteger.ONE))
                .setCertificateNotBefore(Date(now - 60_000L))
                .setCertificateNotAfter(notAfter)
                .build()
            kpg.initialize(spec)
            val kp = kpg.generateKeyPair()
            pubKey = kp.public
            val freshEntry = ks.getEntry(KEY_ALIAS, null) as KeyStore.PrivateKeyEntry
            cert = freshEntry.certificate as X509Certificate
        }

        val pubBytes = pubKey.encoded
        return IdentitySnapshot(
            droprId = DroprIdGenerator.formatIdFromPublicKey(pubBytes),
            fullFingerprintHex = DroprIdGenerator.fullFingerprintHex(cert.encoded),
            publicKeyBytes = pubBytes,
            certificate = cert,
        )
    }

    private fun createEphemeralTestIdentity(): IdentitySnapshot {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val kp = kpg.generateKeyPair()
        val cert = MinimalX509Builder.buildSelfSigned(
            commonName = "Dropr-Test",
            publicKeyBytes = kp.public.encoded,
            signer = { data ->
                Signature.getInstance("SHA256withECDSA").run {
                    initSign(kp.private)
                    update(data)
                    sign()
                }
            },
        )
        val pubBytes = kp.public.encoded
        return IdentitySnapshot(
            droprId = DroprIdGenerator.formatIdFromPublicKey(pubBytes),
            fullFingerprintHex = DroprIdGenerator.fullFingerprintHex(cert.encoded),
            publicKeyBytes = pubBytes,
            certificate = cert,
        )
    }

    fun loadKeyStoreForTls(): Pair<KeyStore, String> = loadKeyStore() to KEY_ALIAS

    fun signWithPrivateKey(payload: ByteArray): ByteArray {
        val ks = loadKeyStore()
        val privateKey = ks.getKey(KEY_ALIAS, null) as PrivateKey
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(privateKey)
        sig.update(payload)
        return sig.sign()
    }
}

/**
 * Minimal self-signed DER X.509 v3 certificate generator used strictly for unit tests or
 * non-Keystore fallback verification where BouncyCastle is not bundled.
 */
object MinimalX509Builder {
    fun buildSelfSigned(
        commonName: String,
        publicKeyBytes: ByteArray,
        signer: (ByteArray) -> ByteArray,
    ): X509Certificate {
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 60_000L)
        val notAfter = Date(now + 365L * 24 * 60 * 60 * 1000)
        val serial = BigInteger(63, SecureRandom()).add(BigInteger.ONE)

        val ecdsaWithSha256 = derSequence(derOid(intArrayOf(1, 2, 840, 10045, 4, 3, 2)))
        val version = derTagged(0, derInteger(BigInteger.valueOf(2)))
        val cnAttr = derSet(derSequence(derOid(intArrayOf(2, 5, 4, 3)), derUtf8(commonName)))
        val name = derSequence(cnAttr)
        val validity = derSequence(derUtcTime(notBefore), derUtcTime(notAfter))
        val tbs = derSequence(
            version,
            derInteger(serial),
            ecdsaWithSha256,
            name,
            validity,
            name,
            publicKeyBytes,
        )
        val signature = signer(tbs)
        val certBytes = derSequence(tbs, ecdsaWithSha256, derBitString(signature))
        val cf = CertificateFactory.getInstance("X.509")
        return cf.generateCertificate(certBytes.inputStream()) as X509Certificate
    }

    private fun derLength(len: Int): ByteArray {
        if (len < 128) return byteArrayOf(len.toByte())
        val bytes = BigInteger.valueOf(len.toLong()).toByteArray()
            .dropWhile { it == 0.toByte() }.toByteArray()
        return byteArrayOf((0x80 or bytes.size).toByte()) + bytes
    }

    private fun wrap(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        out.write(derLength(content.size))
        out.write(content)
        return out.toByteArray()
    }

    private fun derSequence(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        parts.forEach { out.write(it) }
        return wrap(0x30, out.toByteArray())
    }

    private fun derSet(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        parts.forEach { out.write(it) }
        return wrap(0x31, out.toByteArray())
    }

    private fun derTagged(tagNum: Int, content: ByteArray): ByteArray =
        wrap(0xA0 or tagNum, content)

    private fun derInteger(value: BigInteger): ByteArray = wrap(0x02, value.toByteArray())
    private fun derBitString(content: ByteArray): ByteArray = wrap(0x03, byteArrayOf(0) + content)
    private fun derUtf8(value: String): ByteArray = wrap(0x0C, value.toByteArray(Charsets.UTF_8))

    private fun derUtcTime(date: Date): ByteArray {
        val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return wrap(0x17, fmt.format(date).toByteArray(Charsets.US_ASCII))
    }

    private fun derOid(arcs: IntArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(arcs[0] * 40 + arcs[1])
        for (i in 2 until arcs.size) {
            var v = arcs[i]
            val stack = mutableListOf<Int>()
            stack.add(v and 0x7F)
            v = v ushr 7
            while (v > 0) {
                stack.add((v and 0x7F) or 0x80)
                v = v ushr 7
            }
            stack.reversed().forEach { out.write(it) }
        }
        return wrap(0x06, out.toByteArray())
    }
}
