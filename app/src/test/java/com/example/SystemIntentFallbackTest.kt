package com.example

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import com.example.core.transfer.SystemIntentFallback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SystemIntentFallbackTest {

    @Test
    fun extractUrisFromResult_deduplicatesClipDataAndData() {
        val u1 = Uri.parse("content://example.provider/1")
        val u2 = Uri.parse("content://example.provider/2")
        val intent = Intent().apply {
            data = u1
            clipData = ClipData.newRawUri("items", u1).apply {
                addItem(ClipData.Item(u2))
            }
        }

        val extracted = SystemIntentFallback.extractUrisFromResult(intent)
        assertEquals(listOf(u1, u2), extracted)
        assertEquals(emptyList<Uri>(), SystemIntentFallback.extractUrisFromResult(null))
    }

    @Test
    fun buildSystemPickerIntent_usesOpenDocumentThenGetContentChooser() {
        val openDocChooser = SystemIntentFallback.buildSystemPickerIntent(
            mimeTypes = arrayOf("image/*", "video/*"),
            title = "Media",
            preferGetContent = false,
            allowMultiple = true,
        )
        assertEquals(Intent.ACTION_CHOOSER, openDocChooser.action)
        val innerOpenDoc = openDocChooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(innerOpenDoc)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, innerOpenDoc?.action)
        assertEquals("*/*", innerOpenDoc?.type)
        assertTrue(innerOpenDoc?.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false) == true)
        assertEquals(
            listOf("image/*", "video/*"),
            innerOpenDoc?.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList(),
        )
        assertTrue((innerOpenDoc?.flags ?: 0) and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)

        val getContentChooser = SystemIntentFallback.buildSystemPickerIntent(
            mimeTypes = arrayOf("*/*"),
            title = "Files",
            preferGetContent = true,
            allowMultiple = false,
        )
        assertEquals(Intent.ACTION_CHOOSER, getContentChooser.action)
        val innerGetContent = getContentChooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(innerGetContent)
        assertEquals(Intent.ACTION_GET_CONTENT, innerGetContent?.action)
        assertEquals("*/*", innerGetContent?.type)
        assertFalse(innerGetContent?.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false) == true)
    }

    @Test
    fun buildFolderTreePickerIntent_wrapsDocumentTreeInChooser() {
        val chooser = SystemIntentFallback.buildFolderTreePickerIntent(title = "Folder")
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val inner = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(inner)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, inner?.action)
        val flags = inner?.flags ?: 0
        assertTrue(flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertTrue(flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
        assertTrue(flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0)
    }

    @Test
    fun resolveCommonMimeType_handlesSameGroupAndMixedTypes() {
        assertEquals("image/jpeg", SystemIntentFallback.resolveCommonMimeType(listOf("image/jpeg", "image/jpeg")))
        assertEquals("image/*", SystemIntentFallback.resolveCommonMimeType(listOf("image/jpeg", "image/png")))
        assertEquals("*/*", SystemIntentFallback.resolveCommonMimeType(listOf("image/jpeg", "application/pdf")))
        assertEquals("*/*", SystemIntentFallback.resolveCommonMimeType(emptyList()))
    }

    @Test
    fun shareIntentParser_fallsBackToIntentDataForActionSend() {
        val sampleUri = Uri.parse("content://example.provider/report.pdf")
        val intent = Intent(Intent.ACTION_SEND).apply {
            setDataAndType(sampleUri, "application/pdf")
        }
        val parsed = com.example.core.transfer.ShareIntentParser.extractFromIntent(intent)
        assertEquals(listOf(sampleUri), parsed.uris)
        assertEquals("application/pdf", parsed.mimeType)
    }
}
