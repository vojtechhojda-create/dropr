package com.example.core.labs

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.net.toUri
import com.example.core.transfer.ShareItem
import java.io.File
import java.security.SecureRandom

/**
 * Generates and validates short local-LAN Dropr Room codes (Step 10, Dropr Labs — OFF by default).
 * Format: `XXX-XXX` using an unambiguous uppercase alphabet (no 0/O/1/I).
 */
object DroprRoomCode {
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val random = SecureRandom()

    fun generate(): String {
        val raw = buildString(6) {
            repeat(6) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
        }
        return "${raw.substring(0, 3)}-${raw.substring(3, 6)}"
    }

    fun normalize(input: String?): String? {
        val clean = input.orEmpty()
            .uppercase()
            .filter { it in ALPHABET }
        if (clean.length != 6) return null
        return "${clean.substring(0, 3)}-${clean.substring(3, 6)}"
    }

    fun isValid(input: String?): Boolean = normalize(input) != null
}

data class InstalledAppEntry(
    val packageName: String,
    val label: String,
    val versionName: String,
    val apkPath: String,
    val sizeBytes: Long,
)

/**
 * Play-policy compliant APK extractor helper (Step 10, Dropr Labs — OFF by default).
 * Queries only launcher-visible non-system apps declared via `<queries>` in AndroidManifest.xml
 * (does NOT require `QUERY_ALL_PACKAGES` or broad storage permissions).
 */
object ApkExtractor {

    fun listUserApps(context: Context): List<InstalledAppEntry> = runCatching {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }

        val seen = HashSet<String>()
        resolved.mapNotNull { ri ->
            val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
            if (!seen.add(pkg)) return@mapNotNull null
            val appInfo = ri.activityInfo?.applicationInfo ?: return@mapNotNull null
            if ((appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0) return@mapNotNull null
            val apkPath = appInfo.sourceDir ?: return@mapNotNull null
            val apkFile = File(apkPath)
            if (!apkFile.exists() || !apkFile.canRead()) return@mapNotNull null

            val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
            val version = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L)).versionName
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0).versionName
                }
            }.getOrNull().orEmpty().ifBlank { "1.0" }

            InstalledAppEntry(
                packageName = pkg,
                label = label,
                versionName = version,
                apkPath = apkPath,
                sizeBytes = apkFile.length(),
            )
        }.sortedBy { it.label.lowercase() }
    }.getOrDefault(emptyList())

    /** Builds a Dropr [ShareItem] backed by the app's readable APK file. */
    fun toShareItem(entry: InstalledAppEntry): ShareItem? {
        val file = File(entry.apkPath)
        if (!file.exists() || !file.canRead()) return null
        val safeName = entry.label
            .replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .trim('_')
            .ifBlank { entry.packageName }
        return ShareItem(
            displayName = "${safeName}-${entry.versionName}.apk",
            mimeType = "application/vnd.android.package-archive",
            sizeBytes = file.length(),
            uri = file.toUri(),
        )
    }
}
