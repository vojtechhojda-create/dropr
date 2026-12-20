package com.example

import com.example.core.transfer.BrowserServerStatus
import com.example.core.transfer.BrowserShareHtml
import com.example.core.transfer.BrowserSharePayload
import com.example.core.transfer.BrowserShareServer
import com.example.core.transfer.LocalIpResolver
import com.example.core.transfer.TransferStateMachine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

class BrowserShareServerTest {

    @Test
    fun `html escaping neutralizes script injection`() {
        val raw = """<script>alert("x"&'y')</script>"""
        val escaped = BrowserShareHtml.escapeHtml(raw)
        assertFalse(escaped.contains("<script>"))
        assertTrue(escaped.contains("&lt;script&gt;"))
        assertTrue(escaped.contains("&amp;"))
        assertTrue(escaped.contains("&quot;"))
        assertTrue(escaped.contains("&#39;"))
    }

    @Test
    fun `content disposition preserves Czech diacritics using RFC 5987`() {
        val header = BrowserShareServer.buildContentDisposition("zpráva_čeština.pdf")
        assertTrue(header.contains("filename*=UTF-8''"))
        assertTrue(header.contains("%C3%A1"))
        assertTrue(header.contains("%C4%8D"))
    }

    @Test
    fun `deduplicateEntryName handles collisions cleanly`() {
        val used = mutableSetOf<String>()
        assertEquals("photo.jpg", BrowserShareServer.deduplicateEntryName("photo.jpg", used))
        assertEquals("photo (1).jpg", BrowserShareServer.deduplicateEntryName("photo.jpg", used))
        assertEquals("photo (2).jpg", BrowserShareServer.deduplicateEntryName("photo.jpg", used))
    }

    @Test
    fun `ip selector prefers wlan site-local IPv4 over loopback or cellular`() {
        val chosen = LocalIpResolver.selectBestWifiIp(
            listOf(
                LocalIpResolver.InterfaceCandidate("lo", "127.0.0.1", true, true, false, true),
                LocalIpResolver.InterfaceCandidate("rmnet0", "10.0.0.5", false, true, true, true),
                LocalIpResolver.InterfaceCandidate("wlan0", "192.168.1.42", false, true, true, true),
            )
        )
        assertEquals("192.168.1.42", chosen)
    }

    @Test
    fun `server enforces 4GB multi-file ZIP limit`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val server = BrowserShareServer(scope)
            val big = TransferStateMachine.MAX_BROWSER_ZIP_BYTES / 2 + 100
            val started = server.start(
                payloads = listOf(
                    BrowserSharePayload("a.bin", "application/octet-stream", big) { null },
                    BrowserSharePayload("b.bin", "application/octet-stream", big) { null },
                ),
                bindIp = "127.0.0.1",
            )
            assertFalse(started)
            assertEquals(BrowserServerStatus.ERROR_TOO_LARGE, server.session.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `server sets security headers, streams zip, and invalidates one-time link after download`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val server = BrowserShareServer(scope)
        try {
            val started = server.start(
                payloads = listOf(
                    BrowserSharePayload("příloha1.txt", "text/plain", 5) {
                        ByteArrayInputStream("ahoj!".toByteArray())
                    },
                    BrowserSharePayload("příloha2.txt", "text/plain", 4) {
                        ByteArrayInputStream("test".toByteArray())
                    },
                ),
                bindIp = "127.0.0.1",
                timeoutSeconds = 30,
            )
            assertTrue(started)
            val shareUrl = server.session.value.shareUrl
            assertNotNull(shareUrl)

            // 1. Check landing page and headers
            val pageConn = URL(shareUrl).openConnection() as HttpURLConnection
            assertEquals(200, pageConn.responseCode)
            assertEquals("no-store", pageConn.getHeaderField("Cache-Control"))
            assertEquals("no-referrer", pageConn.getHeaderField("Referrer-Policy"))
            val html = pageConn.inputStream.bufferedReader().readText()
            assertTrue(html.contains("Download"))
            pageConn.disconnect()

            // 2. Download streamed ZIP
            val dlConn = URL("$shareUrl/download").openConnection() as HttpURLConnection
            assertEquals(200, dlConn.responseCode)
            assertEquals("application/zip", dlConn.getHeaderField("Content-Type"))
            val entries = mutableMapOf<String, String>()
            ZipInputStream(dlConn.inputStream).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    entries[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
                    zis.closeEntry()
                }
            }
            dlConn.disconnect()
            assertEquals("ahoj!", entries["příloha1.txt"])
            assertEquals("test", entries["příloha2.txt"])

            // 3. Verify token is invalidated and port closes
            Thread.sleep(150)
            assertEquals(BrowserServerStatus.COMPLETED, server.session.value.status)
            val reuseFailed = runCatching {
                val c = URL("$shareUrl/download").openConnection() as HttpURLConnection
                c.connectTimeout = 500
                c.responseCode
            }.getOrDefault(410)
            assertTrue("Expected link to be gone or socket closed, got $reuseFailed", reuseFailed != 200)
        } finally {
            server.stop()
            scope.cancel()
        }
    }
}
