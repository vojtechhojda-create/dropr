package com.example

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import com.example.core.pairing.NfcPairingHelper
import com.example.core.transfer.ShareIntentParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ShareAndNfcTest {

    @Test
    fun extractFromIntent_readsClipDataUriWhenExtraStreamMissing() {
        val sampleUri = Uri.parse("content://com.example.provider/photo/42.jpg")
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            clipData = ClipData.newRawUri("photo", sampleUri)
        }
        val parsed = ShareIntentParser.extractFromIntent(intent)
        assertEquals(listOf(sampleUri), parsed.uris)
        assertEquals("image/jpeg", parsed.mimeType)
    }

    @Test
    fun extractFromIntent_readsMultipleClipDataUris() {
        val uri1 = Uri.parse("content://com.example.provider/1.png")
        val uri2 = Uri.parse("content://com.example.provider/2.png")
        val clip = ClipData.newRawUri("item1", uri1).apply {
            addItem(ClipData.Item(uri2))
        }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            clipData = clip
        }
        val parsed = ShareIntentParser.extractFromIntent(intent)
        assertEquals(listOf(uri1, uri2), parsed.uris)
    }

    @Test
    fun extractFromIntent_readsClipDataTextFallback() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            clipData = ClipData.newPlainText("note", "https://example.org/hello")
        }
        val parsed = ShareIntentParser.extractFromIntent(intent)
        assertEquals("https://example.org/hello", parsed.text)
    }

    @Test
    fun nfcHelper_acceptsValidDroprPairUriAndRejectsOthers() {
        val validPair = com.example.core.pairing.PairingTicket(
            droprId = "ABCDEFGH23",
            name = "Pixel",
            token = "tok123",
            host = "192.168.1.5",
            port = 4444,
        ).toUriString()
        assertEquals(validPair, NfcPairingHelper.parseNdefUriString(validPair))

        val validHs = com.example.core.pairing.HotspotTicket(
            ssid = "Direct-AB",
            password = "secret123",
            port = 4444,
            certFingerprintHex = "00112233445566778899aabbccddeeff",
            token = "tok123",
        ).toUriString()
        assertEquals(validHs, NfcPairingHelper.parseNdefUriString(validHs))

        assertNull(NfcPairingHelper.parseNdefUriString("https://evil.example/payload"))
        assertNull(NfcPairingHelper.parseNdefUriString(""))
    }

    @Test
    fun nfcHelper_extractsDroprUriFromNdefMessage() {
        val validPair = com.example.core.pairing.PairingTicket(
            droprId = "ABCDEFGH23",
            name = "Tablet",
            token = "tok999",
            host = "10.0.0.2",
            port = 4545,
        ).toUriString()
        val message = NdefMessage(arrayOf(NdefRecord.createUri(validPair)))
        assertNotNull(NfcPairingHelper.extractDroprUri(message))
        assertEquals(validPair, NfcPairingHelper.extractDroprUri(message))
    }
}
