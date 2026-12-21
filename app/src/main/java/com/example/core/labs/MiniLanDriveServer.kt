package com.example.core.labs

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.core.transfer.LocalIpResolver
import com.example.core.transfer.formatByteSize
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class DriveFileEntry(
    val index: Int,
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
)

data class MiniDriveStatus(
    val isRunning: Boolean = false,
    val url: String? = null,
    val pin: String = "",
    val downloadCount: Int = 0,
    val error: String? = null,
)

/**
 * Lightweight embedded PIN-protected local LAN HTTP file browser (Dropr Labs #9).
 * Serves only the exact content URIs explicitly picked by the user, with HTML escaping,
 * fixed 4-digit PIN query check, and clean shutdown.
 */
class MiniLanDriveServer(
    private val context: Context,
    private val onStatusChange: (MiniDriveStatus) -> Unit,
) {
    private val running = AtomicBoolean(false)
    private val downloads = AtomicInteger(0)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val workerPool = Executors.newCachedThreadPool()
    @Volatile private var currentFiles: List<DriveFileEntry> = emptyList()
    @Volatile private var currentPin: String = ""
    @Volatile private var currentUrl: String? = null

    fun resolveEntries(uris: List<Uri>): List<DriveFileEntry> {
        val resolver = context.contentResolver
        return uris.mapIndexedNotNull { idx, uri ->
            runCatching {
                var name = "file_${idx + 1}"
                var size = -1L
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0 && !c.isNull(nameIdx)) name = c.getString(nameIdx)
                        val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
                    }
                }
                val mime = resolver.getType(uri) ?: "application/octet-stream"
                DriveFileEntry(
                    index = idx,
                    uri = uri,
                    displayName = name,
                    mimeType = mime,
                    sizeBytes = size.coerceAtLeast(0L),
                )
            }.getOrNull()
        }
    }

    fun start(files: List<DriveFileEntry>): MiniDriveStatus {
        stop()
        if (files.isEmpty()) {
            return MiniDriveStatus(error = "no_files").also(onStatusChange)
        }
        val ip = LocalIpResolver.findLocalWifiIpv4()
        if (ip.isNullOrBlank()) {
            return MiniDriveStatus(error = "no_wifi").also(onStatusChange)
        }
        val pin = "%04d".format(SecureRandom().nextInt(10_000))
        val socket = runCatching { ServerSocket(0) }.getOrNull()
            ?: return MiniDriveStatus(error = "bind_failed").also(onStatusChange)
        socket.soTimeout = 1000

        currentFiles = files
        currentPin = pin
        val url = "http://$ip:${socket.localPort}/"
        currentUrl = url
        serverSocket = socket
        downloads.set(0)
        running.set(true)

        val status = MiniDriveStatus(
            isRunning = true,
            url = url,
            pin = pin,
            downloadCount = 0,
        )
        onStatusChange(status)

        acceptThread = Thread {
            while (running.get()) {
                try {
                    val client = socket.accept()
                    workerPool.execute { handleClient(client) }
                } catch (_: SocketTimeoutException) {
                    // Loop to check running flag
                } catch (_: Throwable) {
                    if (running.get()) break
                }
            }
        }.apply {
            isDaemon = true
            name = "dropr-mini-drive"
            start()
        }
        return status
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        currentUrl = null
        onStatusChange(MiniDriveStatus(isRunning = false))
    }

    private fun handleClient(client: Socket) {
        client.use { sock ->
            sock.soTimeout = 15_000
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            // Drain headers
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
            }

            val parts = requestLine.split(' ')
            if (parts.size < 2 || parts[0] != "GET") {
                sendText(sock, 405, "Method Not Allowed", "text/plain; charset=utf-8", "Only GET is supported.")
                return
            }

            val rawTarget = parts[1]
            val path = rawTarget.substringBefore('?')
            val query = rawTarget.substringAfter('?', "")
            val params = parseQuery(query)
            val providedPin = params["pin"].orEmpty().trim()

            if (providedPin != currentPin) {
                sendText(sock, 200, "OK", "text/html; charset=utf-8", renderPinPage(wrongPin = providedPin.isNotEmpty()))
                return
            }

            if (path.startsWith("/download/")) {
                val idx = path.removePrefix("/download/").toIntOrNull()
                val entry = idx?.let { i -> currentFiles.firstOrNull { it.index == i } }
                if (entry == null) {
                    sendText(sock, 404, "Not Found", "text/plain; charset=utf-8", "File not found.")
                    return
                }
                streamFile(sock, entry)
                val count = downloads.incrementAndGet()
                onStatusChange(
                    MiniDriveStatus(
                        isRunning = running.get(),
                        url = currentUrl,
                        pin = currentPin,
                        downloadCount = count,
                    )
                )
            } else {
                sendText(sock, 200, "OK", "text/html; charset=utf-8", renderListingPage(currentFiles, currentPin))
            }
        }
    }

    private fun streamFile(sock: Socket, entry: DriveFileEntry) {
        val ins = context.contentResolver.openInputStream(entry.uri)
        if (ins == null) {
            sendText(sock, 404, "Not Found", "text/plain; charset=utf-8", "Cannot open file.")
            return
        }
        val safeName = entry.displayName.replace("\"", "_").replace("\r", "").replace("\n", "")
        ins.use { input ->
            val out = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)
            val header = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: ").append(entry.mimeType).append("\r\n")
                if (entry.sizeBytes > 0L) {
                    append("Content-Length: ").append(entry.sizeBytes).append("\r\n")
                }
                append("Content-Disposition: attachment; filename=\"").append(safeName).append("\"\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(header.toByteArray(StandardCharsets.UTF_8))
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
            }
            out.flush()
        }
    }

    private fun sendText(sock: Socket, code: Int, reason: String, contentType: String, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val out = BufferedOutputStream(sock.getOutputStream())
        val header = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        out.write(header.toByteArray(StandardCharsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val k = pair.substringBefore('=')
            val v = pair.substringAfter('=', "")
            if (k.isBlank()) null
            else runCatching {
                URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
            }.getOrNull()
        }.toMap()
    }

    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun renderPinPage(wrongPin: Boolean): String = """
        <!doctype html><html lang="cs"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <title>Dropr Mini Drive</title>
        <style>
          body{margin:0;font-family:system-ui,-apple-system,sans-serif;background:#111827;color:#f3f4f6;display:flex;align-items:center;justify-content:center;min-height:100vh;padding:20px;box-sizing:border-box}
          .card{background:#1f2937;border:1px solid #374151;border-radius:20px;padding:28px;max-width:360px;width:100%;text-align:center}
          h1{font-size:20px;margin:0 0 8px}p{font-size:14px;color:#9ca3af;margin:0 0 18px}
          input{width:100%;box-sizing:border-box;font-size:24px;letter-spacing:8px;text-align:center;padding:12px;border-radius:14px;border:1px solid #4b5563;background:#111827;color:#fff;margin-bottom:14px}
          button{width:100%;padding:13px;border-radius:999px;border:0;background:#34a87a;color:#fff;font-size:15px;font-weight:600;cursor:pointer}
          .err{color:#f87171;font-size:13px;margin-bottom:12px}
        </style></head><body><div class="card">
        <h1>Dropr Mini Drive</h1>
        <p>Zadej 4místný PIN z telefonu.</p>
        ${if (wrongPin) "<div class='err'>Nesprávný PIN</div>" else ""}
        <form method="GET" action="/">
          <input name="pin" inputmode="numeric" maxlength="4" placeholder="••••" autofocus required>
          <button type="submit">Odemknout</button>
        </form></div></body></html>
    """.trimIndent()

    private fun renderListingPage(files: List<DriveFileEntry>, pin: String): String {
        val rows = files.joinToString("\n") { f ->
            val sizeLabel = if (f.sizeBytes > 0L) formatByteSize(f.sizeBytes) else ""
            """
            <a class="row" href="/download/${f.index}?pin=${escapeHtml(pin)}">
              <div class="meta"><strong>${escapeHtml(f.displayName)}</strong><span>${escapeHtml(sizeLabel)}</span></div>
              <span class="dl">Stáhnout</span>
            </a>
            """.trimIndent()
        }
        return """
            <!doctype html><html lang="cs"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <title>Dropr Mini Drive</title>
            <style>
              body{margin:0;font-family:system-ui,-apple-system,sans-serif;background:#111827;color:#f3f4f6;padding:24px;box-sizing:border-box}
              .wrap{max-width:600px;margin:0 auto}
              h1{font-size:22px;margin:0 0 6px}p{font-size:13px;color:#9ca3af;margin:0 0 20px}
              .row{display:flex;align-items:center;justify-content:space-between;gap:12px;text-decoration:none;color:inherit;background:#1f2937;border:1px solid #374151;border-radius:16px;padding:14px 16px;margin-bottom:10px}
              .meta{display:flex;flex-direction:column;min-width:0}
              .meta strong{font-size:15px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
              .meta span{font-size:12px;color:#9ca3af;margin-top:2px}
              .dl{background:#34a87a;color:#fff;padding:7px 14px;border-radius:999px;font-size:13px;font-weight:600;flex-shrink:0}
            </style></head><body><div class="wrap">
            <h1>Dropr Mini Drive</h1>
            <p>Sdíleno lokálně · ${files.size} souborů</p>
            $rows
            </div></body></html>
        """.trimIndent()
    }
}
