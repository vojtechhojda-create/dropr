package com.example.core.labs

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import com.example.core.transfer.ShareItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Helper for Dropr Labs #4 (Scan-to-PC PDF/JPEG creation) and #10 (Drop Prep:
 * EXIF/GPS metadata strip via re-encode, optional resize, and ZIP bundling).
 * Writes outputs to app cache dir — requires zero broad storage permissions.
 */
object DropPrepHelper {

    private fun prepDir(context: Context): File =
        File(context.cacheDir, "dropr_labs_prep").apply { mkdirs() }

    private fun timestamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    /** Applies clean grayscale + slight contrast enhancement for document scans. */
    fun enhanceDocumentBitmap(source: Bitmap, grayscale: Boolean): Bitmap {
        if (!grayscale) return source
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val bw = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.28f
        val offset = (-0.5f * contrast + 0.5f) * 255f
        val cm = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, offset,
                0f, contrast, 0f, 0f, offset,
                0f, 0f, contrast, 0f, offset,
                0f, 0f, 0f, 1f, 0f,
            )
        )
        bw.postConcat(cm)
        paint.colorFilter = ColorMatrixColorFilter(bw)
        canvas.drawBitmap(source, 0f, 0f, paint)
        return out
    }

    suspend fun loadBitmap(context: Context, uri: Uri, maxEdge: Int = 2048): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
                var sample = 1
                val longest = maxOf(bounds.outWidth, bounds.outHeight)
                while (longest / sample > maxEdge * 2) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val decoded = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                } ?: return@runCatching null
                resizeIfNeeded(decoded, maxEdge)
            }.getOrNull()
        }

    private fun resizeIfNeeded(bmp: Bitmap, maxEdge: Int): Bitmap {
        if (maxEdge <= 0) return bmp
        val longest = maxOf(bmp.width, bmp.height)
        if (longest <= maxEdge) return bmp
        val ratio = maxEdge.toFloat() / longest.toFloat()
        val w = (bmp.width * ratio).toInt().coerceAtLeast(1)
        val h = (bmp.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bmp, w, h, true)
    }

    /** Creates a clean JPEG or single-page PDF scan file in cache and returns a ShareItem. */
    suspend fun buildScanShareItem(
        context: Context,
        bitmap: Bitmap,
        grayscale: Boolean,
        asPdf: Boolean,
    ): ShareItem = withContext(Dispatchers.IO) {
        val processed = enhanceDocumentBitmap(bitmap, grayscale)
        val dir = prepDir(context)
        val stamp = timestamp()
        if (asPdf) {
            val file = File(dir, "scan_$stamp.pdf")
            val doc = PdfDocument()
            val pageInfo = PdfDocument.PageInfo.Builder(processed.width, processed.height, 1).create()
            val page = doc.startPage(pageInfo)
            page.canvas.drawBitmap(processed, 0f, 0f, null)
            doc.finishPage(page)
            FileOutputStream(file).use { doc.writeTo(it) }
            doc.close()
            ShareItem(
                displayName = file.name,
                mimeType = "application/pdf",
                sizeBytes = file.length(),
                uri = file.toUri(),
            )
        } else {
            val file = File(dir, "scan_$stamp.jpg")
            FileOutputStream(file).use {
                processed.compress(Bitmap.CompressFormat.JPEG, 88, it)
            }
            ShareItem(
                displayName = file.name,
                mimeType = "image/jpeg",
                sizeBytes = file.length(),
                uri = file.toUri(),
            )
        }
    }

    /**
     * Re-encodes selected images to strip EXIF/GPS metadata, optionally resizes them,
     * and optionally bundles all prepared files into a single ZIP archive.
     */
    suspend fun prepareDropItems(
        context: Context,
        uris: List<Uri>,
        stripMetadata: Boolean,
        maxEdgePx: Int,
        bundleZip: Boolean,
    ): List<ShareItem> = withContext(Dispatchers.IO) {
        val dir = prepDir(context)
        val stamp = timestamp()
        val resolver = context.contentResolver
        val preparedFiles = mutableListOf<Pair<File, String>>()

        uris.forEachIndexed { idx, uri ->
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            val origName = queryDisplayName(context, uri) ?: "item_${idx + 1}"
            val isImage = mime.startsWith("image/")

            if (isImage && (stripMetadata || maxEdgePx > 0)) {
                val bmp = loadBitmap(context, uri, if (maxEdgePx > 0) maxEdgePx else 4096)
                if (bmp != null) {
                    val base = origName.substringBeforeLast('.').ifBlank { "photo_${idx + 1}" }
                    val outFile = File(dir, "${base}_prep_${idx + 1}.jpg")
                    FileOutputStream(outFile).use { fos ->
                        // JPEG re-encoding cleanly strips EXIF/GPS/camera tags
                        bmp.compress(Bitmap.CompressFormat.JPEG, 86, fos)
                    }
                    preparedFiles.add(outFile to "image/jpeg")
                    return@forEachIndexed
                }
            }

            // Copy non-image or unmodified file into cache staging dir
            val safeName = origName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "file_${idx + 1}" }
            val outFile = File(dir, "${idx + 1}_$safeName")
            val copied = runCatching {
                resolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(outFile).use { output -> input.copyTo(output) }
                } != null
            }.getOrDefault(false)
            if (copied && outFile.exists()) {
                preparedFiles.add(outFile to mime)
            }
        }

        if (preparedFiles.isEmpty()) return@withContext emptyList()

        if (bundleZip) {
            val zipFile = File(dir, "dropr_bundle_$stamp.zip")
            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                val usedNames = HashSet<String>()
                preparedFiles.forEach { (file, _) ->
                    var entryName = file.name.replace(Regex("^\\d+_"), "")
                    var suffix = 2
                    while (!usedNames.add(entryName)) {
                        val base = entryName.substringBeforeLast('.')
                        val ext = entryName.substringAfterLast('.', "")
                        entryName = if (ext.isNotEmpty() && ext != base) "${base}_$suffix.$ext" else "${base}_$suffix"
                        suffix++
                    }
                    zos.putNextEntry(ZipEntry(entryName))
                    file.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
            listOf(
                ShareItem(
                    displayName = zipFile.name,
                    mimeType = "application/zip",
                    sizeBytes = zipFile.length(),
                    uri = zipFile.toUri(),
                )
            )
        } else {
            preparedFiles.map { (file, mime) ->
                ShareItem(
                    displayName = file.name.replace(Regex("^\\d+_"), ""),
                    mimeType = mime,
                    sizeBytes = file.length(),
                    uri = file.toUri(),
                )
            }
        }
    }

    fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && !c.isNull(idx)) c.getString(idx) else null
            } else null
        }
    }.getOrNull()

    fun querySizeBytes(context: Context, uri: Uri): Long = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && !c.isNull(idx)) c.getLong(idx) else 0L
            } else 0L
        } ?: 0L
    }.getOrDefault(0L)
}
