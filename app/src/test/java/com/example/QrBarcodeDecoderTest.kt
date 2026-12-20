package com.example

import com.example.core.pairing.DroprTicketRouter
import com.example.core.pairing.HotspotTicket
import com.example.core.pairing.PairingTicket
import com.example.core.pairing.ParsedDroprTicket
import com.example.core.pairing.QrBarcodeDecoder
import com.google.zxing.BarcodeFormat
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrBarcodeDecoderTest {

    private fun renderQrToYuv(payload: String, size: Int = 240, extraStride: Int = 0): Triple<ByteArray, Int, Int> {
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, size, size)
        val stride = size + extraStride
        val yBytes = ByteArray(stride * size) { 0xFF.toByte() }
        for (y in 0 until size) {
            for (x in 0 until size) {
                yBytes[y * stride + x] = if (matrix.get(x, y)) 0x00 else 0xFF.toByte()
            }
        }
        return Triple(yBytes, size, stride)
    }

    @Test
    fun decodeYuvPlane_decodesPairingTicketRoundTrip() {
        val ticket = PairingTicket(
            droprId = "DRP-TEST-42",
            name = "Pixel",
            token = "abc123def456",
            host = "192.168.1.55",
            port = 44321,
        )
        val (bytes, size, stride) = renderQrToYuv(ticket.toUriString(), size = 256, extraStride = 0)
        val decoded = QrBarcodeDecoder().decodeYuvPlane(bytes, size, size, stride)
        assertNotNull(decoded)

        val parsed = DroprTicketRouter.parse(decoded!!)
        assertTrue(parsed is ParsedDroprTicket.Pair)
        val pair = (parsed as ParsedDroprTicket.Pair).ticket
        assertEquals("DRP-TEST-42", pair.droprId)
        assertEquals("abc123def456", pair.token)
        assertEquals("192.168.1.55", pair.host)
        assertEquals(44321, pair.port)
    }

    @Test
    fun decodeYuvPlane_handlesPaddedRowStrideAndHotspotTicket() {
        val hs = HotspotTicket(
            ssid = "AndroidShare_1234",
            password = "secretpass",
            port = 45000,
            certFingerprintHex = "deadbeef",
            token = "tok999",
        )
        val (bytes, size, stride) = renderQrToYuv(hs.toUriString(), size = 240, extraStride = 32)
        val decoded = QrBarcodeDecoder().decodeYuvPlane(bytes, size, size, stride)
        assertNotNull(decoded)

        val parsed = DroprTicketRouter.parse(decoded!!)
        assertTrue(parsed is ParsedDroprTicket.Hotspot)
        assertEquals("AndroidShare_1234", (parsed as ParsedDroprTicket.Hotspot).ticket.ssid)
    }

    @Test
    fun decodeLuminance_returnsNullForBlankFrame() {
        val pixels = IntArray(120 * 120) { 0xFFFFFFFF.toInt() }
        val source = RGBLuminanceSource(120, 120, pixels)
        assertNull(QrBarcodeDecoder().decodeLuminance(source))
    }

    @Test
    fun decodeYuvPlane_returnsNullSafelyForInvalidInputs() {
        val decoder = QrBarcodeDecoder()
        assertNull(decoder.decodeYuvPlane(ByteArray(0), 100, 100, 100))
        assertNull(decoder.decodeYuvPlane(ByteArray(10), 0, 100, 100))
    }
}
