package com.example

import com.example.core.crypto.TransferCrypto
import com.example.core.pairing.HotspotTicket
import com.example.core.pairing.PairingCode
import com.example.core.pairing.PairingTicket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.cert.CertificateException

class PairingAndCryptoTest {

    @Test
    fun `6 digit pairing code is symmetric and deterministic`() {
        val pubA = "public-key-device-A".toByteArray()
        val pubB = "public-key-device-B".toByteArray()
        val token = "tok-123456"

        val codeAB = PairingCode.deriveSixDigitCode(pubA, pubB, token)
        val codeBA = PairingCode.deriveSixDigitCode(pubB, pubA, token)
        val codeOther = PairingCode.deriveSixDigitCode(pubA, pubB, "tok-999999")

        assertEquals(6, codeAB.length)
        assertTrue(codeAB.all { it.isDigit() })
        assertEquals(codeAB, codeBA)
        assertNotEquals(codeAB, codeOther)
    }

    @Test
    fun `pairing and hotspot tickets round trip through URI encoding`() {
        val pair = PairingTicket("AAAA-BBBB-CCCC-DDDD", "Vojtěch Pixel", "tok123", "192.168.1.9", 45678)
        val parsedPair = PairingTicket.parse(pair.toUriString())
        assertEquals(pair, parsedPair)

        val hs = HotspotTicket("Dropr_XYZ", "Pass1234567890ab", 54321, "abcdef012345", "t987")
        val parsedHs = HotspotTicket.parse(hs.toUriString())
        assertEquals(hs, parsedHs)

        val routedPair = com.example.core.pairing.DroprTicketRouter.parse(pair.toUriString())
        assertTrue(routedPair is com.example.core.pairing.ParsedDroprTicket.Pair)
        val routedHs = com.example.core.pairing.DroprTicketRouter.parse(hs.toUriString())
        assertTrue(routedHs is com.example.core.pairing.ParsedDroprTicket.Hotspot)
        assertTrue(com.example.core.pairing.DroprTicketRouter.parse("https://example.com") == null)
    }

    @Test
    fun `chunk copy splits and reassembles stream with exact SHA-256`() {
        val payload = ByteArray(TransferCrypto.CHUNK_SIZE_BYTES * 2 + 1234) { (it % 251).toByte() }
        val expectedSha = TransferCrypto.sha256Hex(payload)
        val out = ByteArrayOutputStream()
        val progressMarks = mutableListOf<Long>()

        val actualSha = TransferCrypto.copyInChunks(
            input = ByteArrayInputStream(payload),
            output = out,
            totalBytes = payload.size.toLong(),
            onProgress = { progressMarks.add(it) },
        )

        assertEquals(expectedSha, actualSha)
        assertTrue(payload.contentEquals(out.toByteArray()))
        assertTrue("Expected at least 3 chunks, got ${progressMarks.size}", progressMarks.size >= 3)
    }

    @Test
    fun `one time token and hotspot password have expected entropy format`() {
        val t1 = TransferCrypto.generateOneTimeToken()
        val t2 = TransferCrypto.generateOneTimeToken()
        assertEquals(32, t1.length) // 128 bits hex
        assertNotEquals(t1, t2)

        val p1 = TransferCrypto.generateHotspotPassword()
        val p2 = TransferCrypto.generateHotspotPassword()
        assertEquals(16, p1.length)
        assertNotEquals(p1, p2)
    }

    @Test
    fun `constant time hex comparison normalizes colons and case`() {
        assertTrue(TransferCrypto.constantTimeEqualsHex("AA:BB:CC", "aabbcc"))
        assertFalse(TransferCrypto.constantTimeEqualsHex("AABBCC", "AABBCD"))
        assertFalse(TransferCrypto.constantTimeEqualsHex("", ""))
    }

    @Test(expected = CertificateException::class)
    fun `pinning trust manager rejects missing certificate chain`() {
        val tm = TransferCrypto.createPinningTrustManager(setOf("deadbeef"))
        tm.checkServerTrusted(null, "ECDHE_ECDSA")
    }
}
