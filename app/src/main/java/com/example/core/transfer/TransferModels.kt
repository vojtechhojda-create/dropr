package com.example.core.transfer

import android.net.Uri
import com.example.core.storage.DeviceKind

/** Shared file or text item selected for transfer. */
data class ShareItem(
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val uri: Uri? = null,
    val textContent: String? = null,
) {
    val isText: Boolean get() = textContent != null && uri == null
}

/** Device discovered over mDNS/NSD on the local Wi-Fi network. */
data class DiscoveredDevice(
    val droprId: String,
    val name: String,
    val host: String,
    val port: Int,
    val deviceKind: DeviceKind = DeviceKind.PHONE,
    val isPaired: Boolean = false,
    val lastSeenMs: Long = 0L,
    val roomCode: String? = null,
)

enum class TransferRoute {
    NONE,
    NEARBY,
    P2P,
}

enum class TransferOutcome {
    ACCEPTED,
    COMPLETED,
    DECLINED,
    EXPIRED,
    CANCELLED,
    INTEGRITY_FAILED,
    ERROR,
}

sealed interface TransferPhase {
    data object Idle : TransferPhase
    data object ChoosingRoute : TransferPhase
    data class SelectingDevice(
        val route: TransferRoute,
        val isScanning: Boolean,
        val secondsRemaining: Int,
    ) : TransferPhase
    data object BrowserQrSharing : TransferPhase
    data class WaitingAcceptance(
        val peerName: String,
        val itemSummary: String,
        val secondsRemaining: Int,
        val isIncoming: Boolean,
        val senderId: String = "",
        val totalBytes: Long = 0L,
        val mimeType: String = "*/*",
        val sha256: String = "",
    ) : TransferPhase
    data class Transferring(
        val peerName: String,
        val fileName: String,
        val bytesTransferred: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long,
        val isIncoming: Boolean,
        val itemIndex: Int = 1,
        val itemCount: Int = 1,
        val etaSeconds: Long? = null,
        val isResumed: Boolean = false,
        val isCancelling: Boolean = false,
    ) : TransferPhase {
        val progress: Float
            get() = if (totalBytes > 0L) (bytesTransferred.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
        val percent: Int get() = (progress * 100f).toInt()
        val overallProgress: Float
            get() = if (itemCount <= 1) {
                progress
            } else {
                (((itemIndex - 1).coerceAtLeast(0)) + progress).div(itemCount.toFloat()).coerceIn(0f, 1f)
            }
    }
    data class Finished(
        val outcome: TransferOutcome,
        val peerName: String,
        val fileName: String? = null,
        val savedLocationLabel: String? = null,
        val savedUri: String? = null,
        val errorMessage: String? = null,
    ) : TransferPhase
}

/** Pure, deterministic state machine for incoming and outgoing transfer request lifecycles. */
object TransferStateMachine {
    const val REQUEST_TIMEOUT_SECONDS = 70
    const val NEARBY_SCAN_SECONDS = 15
    const val HOTSPOT_IDLE_SECONDS = 90
    const val BROWSER_SHARE_SECONDS = 600 // 10 minutes
    const val MAX_BROWSER_ZIP_BYTES = 4L * 1024L * 1024L * 1024L // 4 GB

    enum class RequestEvent {
        ACCEPT,
        DECLINE,
        TIMEOUT,
        CANCEL,
        COMPLETE,
        SHA_MISMATCH,
        FAIL,
    }

    enum class RequestState {
        PENDING,
        TRANSFERRING,
        ACCEPTED_DONE,
        DECLINED,
        EXPIRED,
        CANCELLED,
        INTEGRITY_FAILED,
        ERROR,
    }

    fun transition(current: RequestState, event: RequestEvent): RequestState = when (current) {
        RequestState.PENDING -> when (event) {
            RequestEvent.ACCEPT -> RequestState.TRANSFERRING
            RequestEvent.DECLINE -> RequestState.DECLINED
            RequestEvent.TIMEOUT -> RequestState.EXPIRED
            RequestEvent.CANCEL -> RequestState.CANCELLED
            RequestEvent.FAIL -> RequestState.ERROR
            RequestEvent.COMPLETE, RequestEvent.SHA_MISMATCH -> current
        }
        RequestState.TRANSFERRING -> when (event) {
            RequestEvent.COMPLETE -> RequestState.ACCEPTED_DONE
            RequestEvent.CANCEL -> RequestState.CANCELLED
            RequestEvent.SHA_MISMATCH -> RequestState.INTEGRITY_FAILED
            RequestEvent.FAIL -> RequestState.ERROR
            RequestEvent.ACCEPT, RequestEvent.DECLINE, RequestEvent.TIMEOUT -> current
        }
        else -> current
    }

    /** Decrements countdown timer, clamping to zero. */
    fun tickCountdown(currentSeconds: Int): Int = (currentSeconds - 1).coerceAtLeast(0)

    /** Decides whether an incoming transfer from a peer may skip manual confirmation. */
    fun shouldAutoAccept(isPaired: Boolean, autoAcceptEnabled: Boolean): Boolean =
        isPaired && autoAcceptEnabled
}

/** Pure destination selector based on MIME type per Dropr spec. */
object DestinationResolver {
    enum class Bucket {
        IMAGES_GALLERY,
        DOCUMENTS_DROPR,
        DOWNLOADS_DROPR,
    }

    private val documentExtensions = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
        "odt", "ods", "odp", "txt", "md", "csv", "rtf", "json", "xml",
    )

    fun resolve(mimeType: String, fileName: String): Bucket {
        val cleanMime = mimeType.lowercase().trim()
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when {
            cleanMime.startsWith("image/") -> Bucket.IMAGES_GALLERY
            cleanMime.startsWith("text/") ||
                cleanMime == "application/pdf" ||
                cleanMime.contains("document") ||
                cleanMime.contains("spreadsheet") ||
                cleanMime.contains("presentation") ||
                ext in documentExtensions -> Bucket.DOCUMENTS_DROPR
            else -> Bucket.DOWNLOADS_DROPR
        }
    }

    fun relativeLabel(bucket: Bucket): String = when (bucket) {
        Bucket.IMAGES_GALLERY -> "Pictures/Dropr"
        Bucket.DOCUMENTS_DROPR -> "Documents/Dropr"
        Bucket.DOWNLOADS_DROPR -> "Downloads/Dropr"
    }
}

/** Pure sorting rule for Nearby device discovery: paired first (most recent first), then alphabetical. */
fun List<DiscoveredDevice>.sortedForDropr(): List<DiscoveredDevice> =
    sortedWith(
        compareByDescending<DiscoveredDevice> { it.isPaired }
            .thenByDescending { if (it.isPaired) it.lastSeenMs else 0L }
            .thenBy { it.name.lowercase() }
    )

fun formatByteSize(bytes: Long): String {
    if (bytes < 0L) return "0 B"
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return "%.1f MB".format(mb)
    val gb = mb / 1024.0
    return "%.2f GB".format(gb)
}

fun formatEta(seconds: Long?): String {
    if (seconds == null || seconds < 0L) return "—"
    if (seconds < 60L) return "$seconds s"
    val minutes = seconds / 60L
    val remSec = seconds % 60L
    if (minutes < 60L) return "%d:%02d".format(minutes, remSec)
    val hours = minutes / 60L
    val remMin = minutes % 60L
    return "%d:%02d:%02d".format(hours, remMin, remSec)
}

/**
 * Exponential-moving-average speed and ETA estimator so UI readouts stay readable during bursts.
 */
class TransferSpeedTracker(
    private val totalBytes: Long,
    private val startMs: Long,
    private val alpha: Double = 0.35,
    private val minSampleWindowMs: Long = 150L,
) {
    data class Reading(
        val speedBytesPerSec: Long,
        val etaSeconds: Long?,
    )

    private var lastSampleMs: Long = startMs
    private var lastSampleBytes: Long = 0L
    private var smoothedSpeedBps: Double = 0.0

    fun update(bytesCopiedThisRun: Long, totalTransferred: Long, nowMs: Long): Reading {
        val dt = nowMs - lastSampleMs
        val deltaBytes = (bytesCopiedThisRun - lastSampleBytes).coerceAtLeast(0L)
        if (dt >= minSampleWindowMs && deltaBytes > 0L) {
            val instant = (deltaBytes * 1000.0) / dt.toDouble()
            smoothedSpeedBps = if (smoothedSpeedBps <= 0.0) {
                instant
            } else {
                alpha * instant + (1.0 - alpha) * smoothedSpeedBps
            }
            lastSampleMs = nowMs
            lastSampleBytes = bytesCopiedThisRun
        } else if (smoothedSpeedBps <= 0.0 && bytesCopiedThisRun > 0L) {
            val elapsed = (nowMs - startMs).coerceAtLeast(1L)
            smoothedSpeedBps = (bytesCopiedThisRun * 1000.0) / elapsed.toDouble()
        }

        val speed = smoothedSpeedBps.toLong().coerceAtLeast(0L)
        val remaining = (totalBytes - totalTransferred).coerceAtLeast(0L)
        val eta = if (totalBytes > 0L && speed > 0L && remaining > 0L) {
            ((remaining + speed - 1L) / speed).coerceAtMost(99L * 3600L)
        } else {
            null
        }
        return Reading(speedBytesPerSec = speed, etaSeconds = eta)
    }
}
