package com.example.core.transfer

import com.example.core.crypto.TransferCrypto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Represents a file or text payload exposed through the temporary browser QR server. */
data class BrowserSharePayload(
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val openStream: () -> InputStream?,
)

enum class BrowserServerStatus {
    IDLE,
    SERVING,
    DOWNLOADING,
    COMPLETED,
    EXPIRED,
    STOPPED,
    ERROR_TOO_LARGE,
    ERROR_NO_WIFI,
}

data class BrowserShareSession(
    val status: BrowserServerStatus = BrowserServerStatus.IDLE,
    val shareUrl: String? = null,
    val fileCount: Int = 0,
    val displayTitle: String = "",
    val totalBytes: Long = 0L,
    val secondsRemaining: Int = 0,
    val bytesSent: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
)

/**
 * Pure HTTP/1.1 zero-dependency browser share server bound strictly to the Wi-Fi IPv4 address.
 * - Uses a 128-bit SecureRandom one-time token (never logged or persisted).
 * - Never uses Ktor CallLogging or SLF4J.
 * - Sets Cache-Control: no-store and Referrer-Policy: no-referrer on every response.
 * - Streams single files directly and multiple files as an on-the-fly ZIP (4 GB max).
 * - Allows retrying interrupted downloads until expiration; invalidates link on completion.
 */
class BrowserShareServer(
    private val scope: CoroutineScope,
) {
    private val _session = MutableStateFlow(BrowserShareSession())
    val session: StateFlow<BrowserShareSession> = _session.asStateFlow()

    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var activeToken: String? = null
    private val tokenConsumed = AtomicBoolean(false)
    private var acceptJob: Job? = null
    private var timerJob: Job? = null

    fun start(
        payloads: List<BrowserSharePayload>,
        bindIp: String? = LocalIpResolver.findLocalWifiIpv4(),
        timeoutSeconds: Int = TransferStateMachine.BROWSER_SHARE_SECONDS,
    ): Boolean {
        stop()
        if (payloads.isEmpty()) return false
        val total = payloads.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        if (payloads.size > 1 && total > TransferStateMachine.MAX_BROWSER_ZIP_BYTES) {
            _session.value = BrowserShareSession(
                status = BrowserServerStatus.ERROR_TOO_LARGE,
                fileCount = payloads.size,
                totalBytes = total,
            )
            return false
        }
        val ip = bindIp ?: run {
            _session.value = BrowserShareSession(status = BrowserServerStatus.ERROR_NO_WIFI)
            return false
        }

        val token = TransferCrypto.generateOneTimeToken()
        val socket = runCatching {
            ServerSocket(0, 8, InetAddress.getByName(ip))
        }.getOrNull() ?: run {
            _session.value = BrowserShareSession(status = BrowserServerStatus.ERROR_NO_WIFI)
            return false
        }

        serverSocket = socket
        activeToken = token
        tokenConsumed.set(false)
        val url = "http://$ip:${socket.localPort}/$token"
        val title = if (payloads.size == 1) payloads.first().name else "${payloads.size} files (dropr.zip)"

        _session.value = BrowserShareSession(
            status = BrowserServerStatus.SERVING,
            shareUrl = url,
            fileCount = payloads.size,
            displayTitle = title,
            totalBytes = total,
            secondsRemaining = timeoutSeconds,
        )

        acceptJob = scope.launch(Dispatchers.IO) {
            acceptLoop(socket, token, payloads, title, total)
        }
        timerJob = scope.launch(Dispatchers.Default) {
            var remaining = timeoutSeconds
            while (remaining > 0 && !tokenConsumed.get() && serverSocket != null) {
                delay(1_000L)
                remaining -= 1
                _session.value = _session.value.copy(secondsRemaining = remaining)
            }
            if (!tokenConsumed.get() && serverSocket != null) {
                shutdownSocket()
                _session.value = _session.value.copy(
                    status = BrowserServerStatus.EXPIRED,
                    shareUrl = null,
                    secondsRemaining = 0,
                )
            }
        }
        return true
    }

    private fun acceptLoop(
        socket: ServerSocket,
        expectedToken: String,
        payloads: List<BrowserSharePayload>,
        title: String,
        totalBytes: Long,
    ) {
        while (!socket.isClosed && !tokenConsumed.get()) {
            val client = runCatching { socket.accept() }.getOrNull() ?: break
            scope.launch(Dispatchers.IO) {
                client.use { handleClient(it, expectedToken, payloads, title, totalBytes) }
            }
        }
    }

    private fun handleClient(
        socket: Socket,
        expectedToken: String,
        payloads: List<BrowserSharePayload>,
        title: String,
        totalBytes: Long,
    ) {
        socket.soTimeout = 30_000
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
        val requestLine = runCatching { reader.readLine() }.getOrNull() ?: return
        // Drain request headers without logging them
        while (true) {
            val line = runCatching { reader.readLine() }.getOrNull() ?: break
            if (line.isEmpty()) break
        }

        val parts = requestLine.split(" ")
        if (parts.size < 2 || (parts[0] != "GET" && parts[0] != "HEAD")) {
            writeSimpleResponse(socket.getOutputStream(), 405, "Method Not Allowed", "text/plain", "Method not allowed")
            return
        }

        val rawPath = parts[1].substringBefore("?")
        if (tokenConsumed.get()) {
            writeSimpleResponse(socket.getOutputStream(), 410, "Gone", "text/plain; charset=utf-8", "Link expired.")
            return
        }

        val out = BufferedOutputStream(socket.getOutputStream())
        when (rawPath) {
            "/$expectedToken", "/$expectedToken/" -> {
                val html = BrowserShareHtml.renderPage(
                    title = title,
                    totalBytes = totalBytes,
                    fileCount = payloads.size,
                    downloadHref = "/$expectedToken/download",
                )
                writeSimpleResponse(out, 200, "OK", "text/html; charset=utf-8", html)
            }
            "/$expectedToken/download" -> {
                val completed = streamDownload(out, payloads, totalBytes)
                if (completed && tokenConsumed.compareAndSet(false, true)) {
                    _session.value = _session.value.copy(
                        status = BrowserServerStatus.COMPLETED,
                        shareUrl = null,
                    )
                    shutdownSocket()
                }
            }
            else -> {
                writeSimpleResponse(out, 404, "Not Found", "text/plain; charset=utf-8", "Not found")
            }
        }
    }

    private fun streamDownload(
        out: OutputStream,
        payloads: List<BrowserSharePayload>,
        totalBytes: Long,
    ): Boolean {
        val tracker = TransferSpeedTracker(
            totalBytes = totalBytes,
            startMs = System.currentTimeMillis(),
        )
        _session.value = _session.value.copy(
            status = BrowserServerStatus.DOWNLOADING,
            bytesSent = 0L,
            speedBytesPerSec = 0L,
            etaSeconds = null,
        )
        return try {
            if (payloads.size == 1) {
                val item = payloads.first()
                val stream = item.openStream() ?: return false
                writeStreamHeaders(
                    out = out,
                    contentType = item.mimeType.ifBlank { "application/octet-stream" },
                    filename = item.name,
                    contentLength = item.sizeBytes.takeIf { it >= 0L },
                )
                val buffer = ByteArray(TransferCrypto.CHUNK_SIZE_BYTES)
                var sent = 0L
                stream.use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        sent += read
                        val reading = tracker.update(sent, sent, System.currentTimeMillis())
                        _session.value = _session.value.copy(
                            bytesSent = sent,
                            speedBytesPerSec = reading.speedBytesPerSec,
                            etaSeconds = reading.etaSeconds,
                        )
                    }
                }
                out.flush()
                sent >= item.sizeBytes || item.sizeBytes <= 0L
            } else {
                writeStreamHeaders(
                    out = out,
                    contentType = "application/zip",
                    filename = "dropr-files.zip",
                    contentLength = null,
                )
                val zip = ZipOutputStream(out)
                var sent = 0L
                val usedNames = mutableSetOf<String>()
                for (item in payloads) {
                    val safeName = deduplicateEntryName(item.name, usedNames)
                    zip.putNextEntry(ZipEntry(safeName))
                    val stream = item.openStream() ?: ByteArrayInputStream(ByteArray(0))
                    val buffer = ByteArray(TransferCrypto.CHUNK_SIZE_BYTES)
                    stream.use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            zip.write(buffer, 0, read)
                            sent += read
                            val reading = tracker.update(sent, sent, System.currentTimeMillis())
                            _session.value = _session.value.copy(
                                bytesSent = sent,
                                speedBytesPerSec = reading.speedBytesPerSec,
                                etaSeconds = reading.etaSeconds,
                            )
                        }
                    }
                    zip.closeEntry()
                }
                zip.finish()
                out.flush()
                true
            }
        } catch (_: Exception) {
            // Interrupted download: keep link alive for retry until timeout
            _session.value = _session.value.copy(
                status = BrowserServerStatus.SERVING,
                speedBytesPerSec = 0L,
                etaSeconds = null,
            )
            false
        }
    }

    private fun writeSimpleResponse(
        out: OutputStream,
        code: Int,
        reason: String,
        contentType: String,
        body: String,
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun writeStreamHeaders(
        out: OutputStream,
        contentType: String,
        filename: String,
        contentLength: Long?,
    ) {
        val disposition = buildContentDisposition(filename)
        val headers = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Disposition: $disposition\r\n")
            if (contentLength != null) append("Content-Length: $contentLength\r\n")
            append("Cache-Control: no-store\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    fun stop() {
        timerJob?.cancel()
        acceptJob?.cancel()
        timerJob = null
        acceptJob = null
        activeToken = null
        tokenConsumed.set(true)
        shutdownSocket()
        if (_session.value.status == BrowserServerStatus.SERVING ||
            _session.value.status == BrowserServerStatus.DOWNLOADING
        ) {
            _session.value = _session.value.copy(
                status = BrowserServerStatus.STOPPED,
                shareUrl = null,
            )
        }
    }

    private fun shutdownSocket() {
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    companion object {
        /** RFC 5987 UTF-8 safe Content-Disposition supporting Czech diacritics. */
        fun buildContentDisposition(filename: String): String {
            val clean = filename.replace("\r", "").replace("\n", "").ifBlank { "file" }
            val asciiFallback = clean.replace(Regex("[^\\x20-\\x7E]"), "_")
                .replace("\"", "'")
                .ifBlank { "file" }
            val encoded = URLEncoder.encode(clean, Charsets.UTF_8.name()).replace("+", "%20")
            return "attachment; filename=\"$asciiFallback\"; filename*=UTF-8''$encoded"
        }

        fun deduplicateEntryName(rawName: String, used: MutableSet<String>): String {
            val base = rawName.replace("/", "_").replace("\\", "_").ifBlank { "file" }
            if (used.add(base)) return base
            val stem = base.substringBeforeLast('.', base)
            val ext = base.substringAfterLast('.', "")
            var idx = 1
            while (true) {
                val candidate = if (ext.isNotEmpty() && base.contains('.')) "$stem ($idx).$ext" else "$stem ($idx)"
                if (used.add(candidate)) return candidate
                idx++
            }
        }
    }
}

/** Pure, self-contained HTML generator with strict escaping and zero external resources. */
object BrowserShareHtml {
    fun escapeHtml(input: String): String = buildString(input.length) {
        for (ch in input) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }

    fun renderPage(
        title: String,
        totalBytes: Long,
        fileCount: Int,
        downloadHref: String,
    ): String {
        val safeTitle = escapeHtml(title)
        val safeSize = escapeHtml(formatByteSize(totalBytes))
        val safeHref = escapeHtml(downloadHref)
        val countLabel = if (fileCount == 1) "1 file" else "$fileCount files (ZIP)"
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <meta name="referrer" content="no-referrer" />
              <title>Dropr</title>
              <style>
                body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:#111827;color:#F9FAFB;font-family:system-ui,-apple-system,sans-serif;padding:16px;box-sizing:border-box}
                .card{width:100%;max-width:420px;background:#1F2937;border-radius:28px;padding:24px;box-sizing:border-box}
                .tag{font-size:13px;color:#4ADE80;font-weight:600;margin:0 0 8px}
                h1{font-size:20px;line-height:1.3;margin:0 0 8px;word-break:break-word}
                .meta{font-size:14px;color:#9CA3AF;margin:0 0 20px}
                a.btn{display:block;text-align:center;background:#22C55E;color:#052E16;font-weight:700;text-decoration:none;padding:14px 20px;border-radius:999px;font-size:16px}
                .warn{font-size:12px;color:#9CA3AF;margin:16px 0 0;line-height:1.4}
              </style>
            </head>
            <body>
              <main class="card">
                <p class="tag">Dropr</p>
                <h1>$safeTitle</h1>
                <p class="meta">$countLabel · $safeSize</p>
                <a class="btn" href="$safeHref">Download</a>
                <p class="warn">Use only on a trusted Wi-Fi network. Browser transfer is unencrypted HTTP.</p>
              </main>
            </body>
            </html>
        """.trimIndent()
    }
}
