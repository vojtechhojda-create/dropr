package com.example.core.pairing

import android.app.Activity
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.os.Bundle

/**
 * Pure parser and reader-mode helper for Dropr NFC pairing/hotspot tags (Step 9).
 * Uses modern Android [NfcAdapter.enableReaderMode] (does not rely on deprecated Android Beam).
 * Never logs tag payloads or tokens.
 */
object NfcPairingHelper {

    /**
     * Extracts a valid `dropr://pair?...` or `dropr://hs?...` URI string from raw NDEF record payloads.
     */
    fun parseNdefUriString(rawCandidate: String?): String? {
        val clean = rawCandidate?.trim().orEmpty()
        if (clean.isEmpty()) return null
        val parsed = DroprTicketRouter.parse(clean) ?: return null
        return when (parsed) {
            is ParsedDroprTicket.Pair, is ParsedDroprTicket.Hotspot -> clean
        }
    }

    /**
     * Extracts a Dropr URI from an [NdefMessage]'s URI/text records.
     */
    fun extractDroprUri(message: NdefMessage?): String? {
        if (message == null) return null
        for (record in message.records) {
            val uri = record.toUri()?.toString()
            parseNdefUriString(uri)?.let { return it }

            if (record.tnf == NdefRecord.TNF_WELL_KNOWN && record.type.contentEquals(NdefRecord.RTD_TEXT)) {
                val payload = record.payload
                if (payload.isNotEmpty()) {
                    val langLen = payload[0].toInt() and 0x3F
                    if (payload.size > langLen + 1) {
                        val text = String(payload, langLen + 1, payload.size - langLen - 1, Charsets.UTF_8)
                        parseNdefUriString(text)?.let { return it }
                    }
                }
            }
        }
        return null
    }

    fun isNfcAvailable(activity: Activity): Boolean =
        runCatching { NfcAdapter.getDefaultAdapter(activity) != null }.getOrDefault(false)

    fun enableReaderMode(
        activity: Activity,
        onDroprUri: (String) -> Unit,
        onInvalid: () -> Unit,
    ): Boolean {
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() ?: return false
        val flags = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or
            NfcAdapter.FLAG_READER_NFC_V
        val callback = NfcAdapter.ReaderCallback { tag: Tag ->
            val ndef = runCatching { Ndef.get(tag) }.getOrNull()
            val message = runCatching { ndef?.cachedNdefMessage }.getOrNull()
            val uri = extractDroprUri(message)
            activity.runOnUiThread {
                if (uri != null) onDroprUri(uri) else onInvalid()
            }
        }
        return runCatching {
            adapter.enableReaderMode(activity, callback, flags, Bundle())
            true
        }.getOrDefault(false)
    }

    fun disableReaderMode(activity: Activity) {
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() ?: return
        runCatching { adapter.disableReaderMode(activity) }
    }
}
