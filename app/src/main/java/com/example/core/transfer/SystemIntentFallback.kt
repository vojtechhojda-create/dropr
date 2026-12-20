package com.example.core.transfer

import android.app.Activity
import android.app.DownloadManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings

/**
 * Launches Android system pickers, viewers, and settings screens using resilient fallback chains
 * so user actions route straight to the OS instead of failing with "no app available".
 */
object SystemIntentFallback {

    fun extractUrisFromResult(data: Intent?): List<Uri> {
        if (data == null) return emptyList()
        val collected = LinkedHashSet<Uri>()
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { collected.add(it) }
            }
        }
        data.data?.let { collected.add(it) }
        return collected.toList()
    }

    fun buildSystemPickerIntent(
        mimeTypes: Array<String>,
        title: CharSequence? = null,
        preferGetContent: Boolean = false,
        allowMultiple: Boolean = true,
    ): Intent {
        val action = if (preferGetContent) Intent.ACTION_GET_CONTENT else Intent.ACTION_OPEN_DOCUMENT
        val base = Intent(action).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            when (mimeTypes.size) {
                0 -> type = "*/*"
                1 -> type = mimeTypes[0].ifBlank { "*/*" }
                else -> {
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
                }
            }
            if (allowMultiple) {
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(base, title)
    }

    fun buildFolderTreePickerIntent(title: CharSequence? = null): Intent {
        val base = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
            )
        }
        return Intent.createChooser(base, title)
    }

    fun openFileWithSystem(context: Context, uriString: String, mimeType: String): Boolean {
        val uri = uriString.trim().takeIf { it.isNotEmpty() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
            ?: return openFolderWithSystem(context)
        val resolvedMime = mimeType.trim().ifEmpty { "*/*" }

        val candidates = listOf(
            Intent.createChooser(
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, resolvedMime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                },
                null,
            ).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent.createChooser(
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "*/*")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                },
                null,
            ).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = resolvedMime
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri(null, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                },
                null,
            ).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
        return tryStartFirst(context, candidates) || openFolderWithSystem(context)
    }

    fun openFolderWithSystem(context: Context): Boolean {
        val candidates = listOf(
            Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    "vnd.android.document/directory",
                )
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent.createChooser(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                },
                null,
            ).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_SETTINGS).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
        return tryStartFirst(context, candidates)
    }

    fun openFullScreenIntentSettings(context: Context): Boolean {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                add(
                    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                        data = Uri.parse("package:${context.packageName}")
                        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                add(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                )
            }
            add(appDetailsIntent(context))
            add(
                Intent(Settings.ACTION_SETTINGS).apply {
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        }
        return tryStartFirst(context, candidates)
    }

    fun openAppSettings(context: Context): Boolean {
        val candidates = listOf(
            appDetailsIntent(context),
            Intent(Settings.ACTION_SETTINGS).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
        return tryStartFirst(context, candidates)
    }

    /**
     * Shares one or more Dropr [ShareItem]s via Android's native ACTION_SEND / ACTION_SEND_MULTIPLE
     * system Share Sheet (Intent.createChooser) with proper ClipData and read URI grants.
     */
    fun shareItemsWithAndroidSheet(
        context: Context,
        items: List<ShareItem>,
        chooserTitle: CharSequence? = null,
    ): Boolean {
        if (items.isEmpty()) return false
        val uris = items.mapNotNull { it.uri }
        val textBody = items.firstNotNullOfOrNull { it.textContent?.takeIf(String::isNotBlank) }

        val shareIntent = when {
            uris.size == 1 -> {
                val uri = uris.first()
                val mime = items.firstOrNull { it.uri == uri }?.mimeType?.ifBlank { "*/*" } ?: "*/*"
                Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri(items.firstOrNull { it.uri == uri }?.displayName, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            uris.size > 1 -> {
                val commonMime = resolveCommonMimeType(items.filter { it.uri != null }.map { it.mimeType })
                val clip = ClipData.newRawUri(null, uris.first()).apply {
                    uris.drop(1).forEach { addItem(ClipData.Item(it)) }
                }
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = commonMime
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                    clipData = clip
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            textBody != null -> Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, textBody)
            }
            else -> return false
        }

        val chooser = Intent.createChooser(shareIntent, chooserTitle).apply {
            if (uris.isNotEmpty()) addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(chooser) }.isSuccess
    }

    /** Shares a received file via Android's native ACTION_SEND Share Sheet. */
    fun shareReceivedFileWithAndroidSheet(
        context: Context,
        uriString: String,
        mimeType: String,
        fileName: String,
        chooserTitle: CharSequence? = null,
    ): Boolean {
        val uri = uriString.trim().takeIf { it.isNotEmpty() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
            ?: return false
        val safeMime = mimeType.trim().ifEmpty { "*/*" }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = safeMime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, fileName)
            clipData = ClipData.newRawUri(fileName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(chooser) }.isSuccess
    }

    fun resolveCommonMimeType(mimeTypes: List<String>): String {
        val cleaned = mimeTypes.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return "*/*"
        val first = cleaned.first()
        if (cleaned.all { it == first }) return first
        val firstGroup = first.substringBefore('/')
        return if (firstGroup.isNotEmpty() && cleaned.all { it.substringBefore('/') == firstGroup }) {
            "$firstGroup/*"
        } else {
            "*/*"
        }
    }

    private fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    private fun tryStartFirst(context: Context, intents: List<Intent>): Boolean {
        for (intent in intents) {
            if (runCatching { context.startActivity(intent) }.isSuccess) {
                return true
            }
        }
        return false
    }
}
