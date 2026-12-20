package com.example.core.transfer

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.example.core.prefs.SaveDestinationMode
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream

data class SavedFileResult(
    val uri: String,
    val locationLabel: String,
)

/**
 * Commits verified incoming temp files (.droprpart) into the user's chosen destination:
 * - DOWNLOADS (default): always saves straight to Downloads/Dropr
 * - BY_TYPE: Pictures/Dropr, Documents/Dropr, Downloads/Dropr
 * - CUSTOM_FOLDER: user-selected SAF tree folder
 *
 * Includes safe app-private fallback on API 24-28 (prior to Scoped Storage / MediaStore.Downloads).
 */
class FileSaver(private val context: Context) {

    fun createTempPartFile(): File {
        val dir = File(context.cacheDir, "incoming").apply { mkdirs() }
        return File.createTempFile("dropr_", ".droprpart", dir)
    }

    /** Returns a deterministic `.droprpart` file keyed by a safe hex hash for resumable transfers (Step 7). */
    fun getOrCreateResumablePartFile(transferKey: String): File {
        val safeKey = transferKey.lowercase().filter { it in '0'..'9' || it in 'a'..'f' }.take(24)
            .ifEmpty { return createTempPartFile() }
        val dir = File(context.cacheDir, "incoming").apply { mkdirs() }
        return File(dir, "resume_$safeKey.droprpart")
    }

    fun deleteTempFile(file: File?) {
        if (file != null && file.exists()) {
            runCatching { file.delete() }
        }
    }

    fun clearStaleTempFiles(maxAgeMs: Long = 24L * 60L * 60L * 1000L) {
        val dir = File(context.cacheDir, "incoming")
        if (dir.exists()) {
            val cutoff = System.currentTimeMillis() - maxAgeMs
            dir.listFiles()?.forEach { f ->
                if (f.name.endsWith(".droprpart") && f.lastModified() < cutoff) {
                    runCatching { f.delete() }
                }
            }
        }
    }

    fun commitFile(
        tempFile: File,
        fileName: String,
        mimeType: String,
        saveMode: SaveDestinationMode = SaveDestinationMode.DOWNLOADS,
        customTreeUri: String?,
        customFolderLabel: String?,
    ): SavedFileResult? {
        val safeName = sanitizeFilename(fileName)
        val safeMime = mimeType.ifBlank { "application/octet-stream" }

        // 1. User-selected SAF folder when custom mode is active
        if (saveMode == SaveDestinationMode.CUSTOM_FOLDER && !customTreeUri.isNullOrBlank()) {
            val saved = saveToSafTree(tempFile, safeName, safeMime, Uri.parse(customTreeUri))
            if (saved != null) {
                return SavedFileResult(
                    uri = saved.toString(),
                    locationLabel = customFolderLabel ?: "Dropr",
                )
            }
        }

        // 2. Determine bucket from mode (default: always Downloads/Dropr)
        val bucket = when (saveMode) {
            SaveDestinationMode.BY_TYPE -> DestinationResolver.resolve(safeMime, safeName)
            SaveDestinationMode.DOWNLOADS,
            SaveDestinationMode.CUSTOM_FOLDER -> DestinationResolver.Bucket.DOWNLOADS_DROPR
        }

        // 3. API 29+ Scoped Storage MediaStore (zero storage permissions required)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val (collection, relativePath) = when (bucket) {
                DestinationResolver.Bucket.IMAGES_GALLERY ->
                    MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                        "${Environment.DIRECTORY_PICTURES}/Dropr"
                DestinationResolver.Bucket.DOCUMENTS_DROPR ->
                    MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                        "${Environment.DIRECTORY_DOCUMENTS}/Dropr"
                DestinationResolver.Bucket.DOWNLOADS_DROPR ->
                    MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                        "${Environment.DIRECTORY_DOWNLOADS}/Dropr"
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, safeMime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val itemUri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return null
            return try {
                val out: OutputStream = resolver.openOutputStream(itemUri)
                    ?: throw IllegalStateException("Cannot open destination stream")
                out.use { output ->
                    FileInputStream(tempFile).use { input ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }
                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(itemUri, doneValues, null, null)
                SavedFileResult(
                    uri = itemUri.toString(),
                    locationLabel = DestinationResolver.relativeLabel(bucket),
                )
            } catch (_: Exception) {
                runCatching { resolver.delete(itemUri, null, null) }
                null
            }
        }

        // 4. API 24-28 safe zero-permission app-external directory fallback
        val envDir = when (bucket) {
            DestinationResolver.Bucket.IMAGES_GALLERY -> Environment.DIRECTORY_PICTURES
            DestinationResolver.Bucket.DOCUMENTS_DROPR -> Environment.DIRECTORY_DOCUMENTS
            DestinationResolver.Bucket.DOWNLOADS_DROPR -> Environment.DIRECTORY_DOWNLOADS
        }
        val baseDir = context.getExternalFilesDir(envDir) ?: File(context.filesDir, "received")
        val targetDir = File(baseDir, "Dropr").apply { mkdirs() }
        val targetFile = uniqueTargetFile(targetDir, safeName)
        return runCatching {
            FileInputStream(tempFile).use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            SavedFileResult(
                uri = Uri.fromFile(targetFile).toString(),
                locationLabel = DestinationResolver.relativeLabel(bucket),
            )
        }.getOrNull()
    }

    private fun uniqueTargetFile(dir: File, safeName: String): File {
        var candidate = File(dir, safeName)
        if (!candidate.exists()) return candidate
        val dot = safeName.lastIndexOf('.')
        val stem = if (dot > 0) safeName.substring(0, dot) else safeName
        val ext = if (dot > 0) safeName.substring(dot) else ""
        var index = 1
        while (candidate.exists()) {
            candidate = File(dir, "$stem ($index)$ext")
            index += 1
        }
        return candidate
    }

    private fun saveToSafTree(
        tempFile: File,
        safeName: String,
        safeMime: String,
        treeUri: Uri,
    ): Uri? = runCatching {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        val newUri = DocumentsContract.createDocument(
            context.contentResolver,
            parentDocUri,
            safeMime,
            safeName,
        ) ?: return null
        context.contentResolver.openOutputStream(newUri)?.use { out ->
            FileInputStream(tempFile).use { input ->
                input.copyTo(out, bufferSize = 64 * 1024)
            }
        } ?: run {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, newUri) }
            return null
        }
        newUri
    }.getOrNull()

    fun openFileIntent(uriString: String, mimeType: String): Intent =
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(uriString), mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun openFolderIntent(locationLabel: String): Intent =
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI
                } else {
                    Uri.fromFile(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir)
                },
                "vnd.android.document/directory",
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    private fun sanitizeFilename(raw: String): String =
        raw.replace("/", "_").replace("\\", "_").replace("\u0000", "").trim().ifBlank { "dropr_file" }
}
