package com.example.core.transfer

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.example.R
import com.example.ShareReceiverActivity
import com.example.core.storage.PairedDeviceEntity

/**
 * Pure parser for incoming Android share intents (ACTION_SEND, ACTION_SEND_MULTIPLE)
 * and direct-share shortcut selector respecting getMaxShortcutCountPerActivity().
 */
object ShareIntentParser {
    data class ParsedRawShare(
        val uris: List<Uri> = emptyList(),
        val text: String? = null,
        val mimeType: String = "*/*",
        val targetDeviceId: String? = null,
    )

    fun parseRaw(
        action: String?,
        mimeType: String?,
        singleStream: Uri?,
        multipleStreams: List<Uri?>?,
        sharedText: String?,
        shortcutId: String?,
    ): ParsedRawShare {
        val safeMime = mimeType?.takeIf { it.isNotBlank() } ?: "*/*"
        return when (action) {
            Intent.ACTION_SEND -> {
                if (singleStream != null) {
                    ParsedRawShare(
                        uris = listOf(singleStream),
                        mimeType = safeMime,
                        targetDeviceId = shortcutId,
                    )
                } else if (!sharedText.isNullOrBlank()) {
                    ParsedRawShare(
                        text = sharedText,
                        mimeType = "text/plain",
                        targetDeviceId = shortcutId,
                    )
                } else {
                    ParsedRawShare()
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val cleaned = multipleStreams?.filterNotNull().orEmpty()
                ParsedRawShare(
                    uris = cleaned,
                    mimeType = safeMime,
                    targetDeviceId = shortcutId,
                )
            }
            else -> ParsedRawShare()
        }
    }

    @Suppress("DEPRECATION")
    fun extractFromIntent(intent: Intent?): ParsedRawShare {
        if (intent == null) return ParsedRawShare()
        val action = intent.action
        val single: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        val multi: List<Uri?>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
        }
        var text = intent.getStringExtra(Intent.EXTRA_TEXT)
        val shortcutId = intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID)

        // Fallback to ClipData — many Android galleries, browsers, and file managers put URIs/text here
        val clipUris = mutableListOf<Uri>()
        intent.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                val item = clip.getItemAt(i) ?: continue
                item.uri?.let { clipUris.add(it) }
                if (text.isNullOrBlank() && item.text != null) {
                    text = item.text.toString()
                }
            }
        }

        val resolvedSingle = single ?: clipUris.firstOrNull() ?: intent.data
        val resolvedMulti = when {
            !multi.isNullOrEmpty() -> multi
            clipUris.isNotEmpty() -> clipUris
            intent.data != null -> listOf(intent.data)
            else -> null
        }

        return parseRaw(action, intent.type, resolvedSingle, resolvedMulti, text, shortcutId)
    }

    fun resolveShareItems(context: Context, parsed: ParsedRawShare): List<ShareItem> {
        val items = mutableListOf<ShareItem>()
        if (!parsed.text.isNullOrBlank()) {
            val bytes = parsed.text.toByteArray(Charsets.UTF_8)
            items.add(
                ShareItem(
                    displayName = "dropr-note.txt",
                    mimeType = "text/plain",
                    sizeBytes = bytes.size.toLong(),
                    textContent = parsed.text,
                )
            )
        }
        val resolver = context.contentResolver
        for (uri in parsed.uris) {
            var name = "file"
            var size = 0L
            runCatching {
                resolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                    }
                }
            }
            val mime = resolver.getType(uri) ?: parsed.mimeType
            items.add(
                ShareItem(
                    displayName = name,
                    mimeType = mime,
                    sizeBytes = size,
                    uri = uri,
                )
            )
        }
        return items
    }

    /** Pure selector returning most recently used paired devices clamped to [maxCount]. */
    fun selectShortcuts(devices: List<PairedDeviceEntity>, maxCount: Int): List<PairedDeviceEntity> {
        if (maxCount <= 0) return emptyList()
        return devices
            .sortedWith(compareByDescending<PairedDeviceEntity> { it.lastSeenMs }.thenBy { it.name.lowercase() })
            .take(maxCount)
    }

    fun syncDirectShareShortcuts(context: Context, pairedDevices: List<PairedDeviceEntity>) {
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return
        val max = sm.maxShortcutCountPerActivity.coerceAtLeast(0)
        val chosen = selectShortcuts(pairedDevices, max)
        val shortcuts = chosen.map { dev ->
            val intent = Intent(context, ShareReceiverActivity::class.java).apply {
                action = Intent.ACTION_SEND
                type = "*/*"
                putExtra(Intent.EXTRA_SHORTCUT_ID, dev.droprId)
            }
            ShortcutInfo.Builder(context, dev.droprId)
                .setShortLabel(dev.name.take(16))
                .setLongLabel(dev.name.take(32))
                .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
                .setCategories(setOf("com.example.category.DIRECT_SHARE_TARGET"))
                .setIntent(intent)
                .setLongLived(true)
                .build()
        }
        runCatching { sm.dynamicShortcuts = shortcuts }
    }

    fun removeShortcut(context: Context, droprId: String) {
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return
        runCatching { sm.removeDynamicShortcuts(listOf(droprId)) }
    }
}
