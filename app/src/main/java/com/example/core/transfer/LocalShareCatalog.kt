package com.example.core.transfer

import android.content.ContentUris
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.LruCache
import android.webkit.MimeTypeMap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.core.storage.ReceivedFileEntity
import java.io.File

/** Origin label for items displayed directly inside the in-app Send bottom sheet. */
enum class LocalCatalogSource {
    RECENT,
    RECEIVED,
    SAVED_FOLDER,
    OWNED_MEDIA,
    APP_FILES,
}

/** Category filter inside the compact in-app Send bottom sheet. */
enum class LocalCatalogFilter {
    ALL,
    IMAGES,
    FILES,
}

/** Accessible local image or file entry discovered without broad storage permissions. */
data class LocalCatalogEntry(
    val key: String,
    val item: ShareItem,
    val source: LocalCatalogSource,
    val lastModifiedMs: Long,
    val isImage: Boolean,
)

/**
 * Enumerates real local images and files that Dropr can read directly inside the app
 * with ZERO broad storage permissions (Google Play Policy compliant — never uses
 * READ_EXTERNAL_STORAGE, READ_MEDIA_IMAGES, or READ_MEDIA_VIDEO):
 *
 * 1. Recent session items
 * 2. Files recorded in Dropr's Room history
 * 3. User's persisted SAF save folder (if configured in Settings)
 * 4. MediaStore entries owned/created by Dropr (readable without permissions on Android 10+)
 * 5. App-private shareable directories (filesDir/shared, externalFilesDir media/docs/downloads)
 */
object LocalShareCatalog {

    private const val MAX_ENTRIES = 80
    private const val MAX_FOLDER_DEPTH = 2
    private const val MAX_THUMB_CACHE_ITEMS = 28

    private val imageExtensions = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif",
    )

    private val thumbnailCache = object : LruCache<String, ImageBitmap>(MAX_THUMB_CACHE_ITEMS) {}

    fun isImageMimeOrName(mimeType: String, fileName: String): Boolean {
        val mime = mimeType.lowercase()
        if (mime.startsWith("image/")) return true
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in imageExtensions
    }

    /** Pure filter & search helper (unit-tested on JVM). */
    fun filterEntries(
        entries: List<LocalCatalogEntry>,
        filter: LocalCatalogFilter,
        query: String,
    ): List<LocalCatalogEntry> {
        val cleanQuery = query.trim().lowercase()
        return entries.filter { entry ->
            val matchesFilter = when (filter) {
                LocalCatalogFilter.ALL -> true
                LocalCatalogFilter.IMAGES -> entry.isImage
                LocalCatalogFilter.FILES -> !entry.isImage
            }
            val matchesQuery = cleanQuery.isEmpty() ||
                entry.item.displayName.lowercase().contains(cleanQuery)
            matchesFilter && matchesQuery
        }
    }

    /** Pure deduplication & sorting helper (unit-tested on JVM). */
    fun mergeAndSort(
        candidates: List<LocalCatalogEntry>,
        maxItems: Int = MAX_ENTRIES,
    ): List<LocalCatalogEntry> {
        val byKey = LinkedHashMap<String, LocalCatalogEntry>()
        for (entry in candidates) {
            if (entry.item.displayName.isBlank()) continue
            val existing = byKey[entry.key]
            if (existing == null || entry.source.ordinal < existing.source.ordinal) {
                byKey[entry.key] = entry
            }
        }
        return byKey.values
            .sortedWith(
                compareByDescending<LocalCatalogEntry> { it.lastModifiedMs }
                    .thenBy { it.source.ordinal }
                    .thenBy { it.item.displayName.lowercase() }
            )
            .take(maxItems)
    }

    /** Scans all zero-permission local sources. Safe to call on Dispatchers.IO. */
    fun scan(
        context: Context,
        recentItems: List<ShareItem>,
        receivedFiles: List<ReceivedFileEntity>,
        savedFolderTreeUri: String?,
    ): List<LocalCatalogEntry> {
        val appContext = context.applicationContext
        val collected = mutableListOf<LocalCatalogEntry>()
        val now = System.currentTimeMillis()

        // 1. Recent picks from the current session
        recentItems.forEachIndexed { idx, item ->
            val uri = item.uri ?: return@forEachIndexed
            val key = uri.toString()
            collected.add(
                LocalCatalogEntry(
                    key = key,
                    item = item,
                    source = LocalCatalogSource.RECENT,
                    lastModifiedMs = now - idx,
                    isImage = isImageMimeOrName(item.mimeType, item.displayName),
                )
            )
        }

        // 2. Files previously received in Dropr (Room history)
        for (rec in receivedFiles) {
            if (rec.savedUri.isBlank()) continue
            val uri = runCatching { Uri.parse(rec.savedUri) }.getOrNull() ?: continue
            val mime = rec.mimeType.ifBlank { guessMimeType(rec.fileName) }
            collected.add(
                LocalCatalogEntry(
                    key = uri.toString(),
                    item = ShareItem(
                        displayName = rec.fileName,
                        mimeType = mime,
                        sizeBytes = rec.sizeBytes.coerceAtLeast(0L),
                        uri = uri,
                    ),
                    source = LocalCatalogSource.RECEIVED,
                    lastModifiedMs = rec.receivedAtMs,
                    isImage = isImageMimeOrName(mime, rec.fileName),
                )
            )
        }

        // 3. User's persisted SAF save folder (no external app opened)
        if (!savedFolderTreeUri.isNullOrBlank()) {
            runCatching {
                val treeUri = Uri.parse(savedFolderTreeUri)
                scanSafTree(appContext, treeUri, collected)
            }
        }

        // 4. MediaStore collections via ContentResolver (app-accessible rows without broad storage permissions)
        runCatching {
            scanMediaStoreCollection(
                context = appContext,
                collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                defaultMime = "image/jpeg",
                out = collected,
            )
        }
        runCatching {
            scanMediaStoreCollection(
                context = appContext,
                collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                defaultMime = "video/mp4",
                out = collected,
            )
        }
        runCatching {
            scanMediaStoreFilesCollection(
                context = appContext,
                collection = MediaStore.Files.getContentUri("external"),
                out = collected,
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                scanMediaStoreCollection(
                    context = appContext,
                    collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    defaultMime = "application/octet-stream",
                    out = collected,
                )
            }
        }

        // 5. App-private shareable directories (never leaks internal DB/keystore files)
        val privateDirs = listOfNotNull(
            File(appContext.filesDir, "shared"),
            appContext.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
            appContext.getExternalFilesDir(Environment.DIRECTORY_DCIM),
            appContext.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
            appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
        )
        for (dir in privateDirs) {
            runCatching { scanDirectory(dir, depth = 0, out = collected) }
        }

        return mergeAndSort(collected)
    }

    /** Decodes a small downsampled in-memory thumbnail for an image URI. Call on Dispatchers.IO. */
    fun loadImageThumbnail(context: Context, uri: Uri, maxPx: Int = 200): ImageBitmap? {
        val cacheKey = "${uri}_$maxPx"
        thumbnailCache.get(cacheKey)?.let { return it }

        val resolver = context.applicationContext.contentResolver
        val bitmap = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxPx * 2 || bounds.outHeight / sampleSize > maxPx * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        }.getOrNull() ?: return null

        val imageBitmap = bitmap.asImageBitmap()
        thumbnailCache.put(cacheKey, imageBitmap)
        return imageBitmap
    }

    private fun scanMediaStoreCollection(
        context: Context,
        collection: Uri,
        defaultMime: String,
        out: MutableList<LocalCatalogEntry>,
    ) {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        context.contentResolver.query(
            collection,
            projection,
            null,
            null,
            "${MediaStore.MediaColumns.DATE_MODIFIED} DESC",
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val dateIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)

            var count = 0
            while (cursor.moveToNext() && count < 40) {
                val id = cursor.getLong(idIdx)
                val name = cursor.getString(nameIdx)?.takeIf { it.isNotBlank() } ?: continue
                val size = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                if (size == 0L) continue
                val mime = cursor.getString(mimeIdx)?.takeIf { it.isNotBlank() }
                    ?: guessMimeType(name, defaultMime)
                val modifiedMs = cursor.getLong(dateIdx).coerceAtLeast(0L) * 1000L
                val uri = ContentUris.withAppendedId(collection, id)
                out.add(
                    LocalCatalogEntry(
                        key = uri.toString(),
                        item = ShareItem(
                            displayName = name,
                            mimeType = mime,
                            sizeBytes = size,
                            uri = uri,
                        ),
                        source = LocalCatalogSource.OWNED_MEDIA,
                        lastModifiedMs = modifiedMs,
                        isImage = isImageMimeOrName(mime, name),
                    )
                )
                count += 1
            }
        }
    }

    private fun scanMediaStoreFilesCollection(
        context: Context,
        collection: Uri,
        out: MutableList<LocalCatalogEntry>,
    ) {
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
        )
        val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} != ?"
        val selectionArgs = arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_NONE.toString())
        context.contentResolver.query(
            collection,
            projection,
            selection,
            selectionArgs,
            "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC",
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns._ID)
            val nameIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
            val sizeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
            val dateIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
            if (idIdx < 0 || nameIdx < 0 || sizeIdx < 0) return

            var count = 0
            while (cursor.moveToNext() && count < 40) {
                val id = cursor.getLong(idIdx)
                val name = cursor.getString(nameIdx)?.takeIf { it.isNotBlank() } ?: continue
                val size = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                if (size == 0L) continue
                val rawMime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                val mime = rawMime?.takeIf { it.isNotBlank() } ?: guessMimeType(name)
                val modifiedMs = if (dateIdx >= 0) cursor.getLong(dateIdx).coerceAtLeast(0L) * 1000L else 0L
                val uri = ContentUris.withAppendedId(collection, id)
                out.add(
                    LocalCatalogEntry(
                        key = uri.toString(),
                        item = ShareItem(
                            displayName = name,
                            mimeType = mime,
                            sizeBytes = size,
                            uri = uri,
                        ),
                        source = LocalCatalogSource.OWNED_MEDIA,
                        lastModifiedMs = modifiedMs,
                        isImage = isImageMimeOrName(mime, name),
                    )
                )
                count += 1
            }
        }
    }

    private fun scanSafTree(
        context: Context,
        treeUri: Uri,
        out: MutableList<LocalCatalogEntry>,
    ) {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
            val modIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

            var count = 0
            while (cursor.moveToNext() && count < 40) {
                val childId = cursor.getString(idIdx) ?: continue
                val mime = cursor.getString(mimeIdx) ?: "application/octet-stream"
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                val name = cursor.getString(nameIdx)?.takeIf { it.isNotBlank() } ?: continue
                val size = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                val modifiedMs = cursor.getLong(modIdx).coerceAtLeast(0L)
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                out.add(
                    LocalCatalogEntry(
                        key = docUri.toString(),
                        item = ShareItem(
                            displayName = name,
                            mimeType = mime,
                            sizeBytes = size,
                            uri = docUri,
                        ),
                        source = LocalCatalogSource.SAVED_FOLDER,
                        lastModifiedMs = modifiedMs,
                        isImage = isImageMimeOrName(mime, name),
                    )
                )
                count += 1
            }
        }
    }

    private fun scanDirectory(
        dir: File,
        depth: Int,
        out: MutableList<LocalCatalogEntry>,
    ) {
        if (!dir.exists() || !dir.isDirectory || depth > MAX_FOLDER_DEPTH) return
        val files = dir.listFiles() ?: return
        for (file in files) {
            if (file.name.startsWith(".")) continue
            if (file.isDirectory) {
                scanDirectory(file, depth + 1, out)
            } else if (file.isFile && file.length() > 0L) {
                val name = file.name
                val mime = guessMimeType(name)
                val uri = Uri.fromFile(file)
                out.add(
                    LocalCatalogEntry(
                        key = uri.toString(),
                        item = ShareItem(
                            displayName = name,
                            mimeType = mime,
                            sizeBytes = file.length(),
                            uri = uri,
                        ),
                        source = LocalCatalogSource.APP_FILES,
                        lastModifiedMs = file.lastModified(),
                        isImage = isImageMimeOrName(mime, name),
                    )
                )
            }
        }
    }

    private fun guessMimeType(fileName: String, fallback: String = "application/octet-stream"): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty()) return fallback
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: fallback
    }
}
