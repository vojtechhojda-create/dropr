package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.transfer.BrowserShareSession
import com.example.core.transfer.ShareItem
import com.example.core.transfer.TransferPhase
import com.example.core.transfer.formatByteSize
import com.example.core.transfer.formatEta
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWaiting

/**
 * Dedicated active file transfer view showing animated progress bars, live smoothed speed,
 * estimated time remaining, optional batch queue, and safe cancellation controls.
 */
@Composable
fun FileTransferView(
    phase: TransferPhase.Transferring,
    queueItems: List<ShareItem>,
    onRequestCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val smoothProgress by animateFloatAsState(
        targetValue = phase.progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "file_progress",
    )
    val smoothOverall by animateFloatAsState(
        targetValue = phase.overallProgress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "overall_progress",
    )
    val hasQueue = !phase.isIncoming && phase.itemCount > 1 && queueItems.size > 1
    var queueExpanded by remember { mutableStateOf(true) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("file_transfer_view"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header: animated orbital mark + direction + security/resume badges
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            DroprBrandMark(
                badgeSize = 54.dp,
                mode = if (phase.isCancelling) DroprMarkMode.IDLE else DroprMarkMode.TRANSFERRING,
                progress = smoothOverall,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (phase.isCancelling) {
                        stringResource(R.string.transfer_cancelling)
                    } else if (phase.isIncoming) {
                        stringResource(R.string.sheet_receiving_from, phase.peerName)
                    } else {
                        stringResource(R.string.sheet_sending_to, phase.peerName)
                    },
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TransferStatusPill(
                        icon = Icons.Outlined.Lock,
                        label = stringResource(R.string.brand_mtls_pill),
                        tint = StatusConnected,
                    )
                    if (phase.isResumed) {
                        TransferStatusPill(
                            icon = Icons.Outlined.Restore,
                            label = stringResource(R.string.transfer_resumed_badge),
                            tint = StatusWaiting,
                        )
                    }
                }
            }
        }

        // Main file progress card
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = fileTypeIcon(phase.fileName, null),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = phase.fileName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("transfer_file_name"),
                        )
                        val byteLine = if (phase.totalBytes > 0L) {
                            stringResource(
                                R.string.transfer_size_of_total,
                                formatByteSize(phase.bytesTransferred),
                                formatByteSize(phase.totalBytes),
                            )
                        } else {
                            formatByteSize(phase.bytesTransferred)
                        }
                        Text(
                            text = byteLine,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "${phase.percent}%",
                        style = MaterialTheme.typography.headlineMedium,
                        color = if (phase.isCancelling) StatusError else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("transfer_percent_label"),
                    )
                }

                DroprAnimatedProgressBar(
                    progress = smoothProgress,
                    isIndeterminate = phase.isCancelling || phase.totalBytes <= 0L,
                    isActive = !phase.isCancelling && phase.speedBytesPerSec > 0L,
                    accentColor = if (phase.isCancelling) StatusError else MaterialTheme.colorScheme.primary,
                    barHeight = 10.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("transfer_progress_bar"),
                )

                if (phase.itemCount > 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.transfer_overall_progress),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = stringResource(
                                    R.string.transfer_file_of_total,
                                    phase.itemIndex.coerceIn(1, phase.itemCount),
                                    phase.itemCount,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("transfer_batch_label"),
                            )
                        }
                        DroprAnimatedProgressBar(
                            progress = smoothOverall,
                            isIndeterminate = phase.isCancelling,
                            isActive = false,
                            accentColor = StatusConnected,
                            barHeight = 5.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("transfer_overall_progress_bar"),
                        )
                    }
                }
            }
        }

        // Telemetry stat cards: Speed, Remaining ETA, Transferred
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val speedText = when {
                phase.isCancelling -> "—"
                phase.speedBytesPerSec > 0L ->
                    stringResource(R.string.transfer_speed_per_sec, formatByteSize(phase.speedBytesPerSec))
                else -> stringResource(R.string.transfer_measuring)
            }
            TelemetryStatCard(
                icon = Icons.Outlined.Speed,
                label = stringResource(R.string.transfer_speed_label),
                value = speedText,
                modifier = Modifier
                    .weight(1f)
                    .testTag("transfer_speed_stat"),
            )
            TelemetryStatCard(
                icon = Icons.Outlined.Schedule,
                label = stringResource(R.string.transfer_eta_label),
                value = if (phase.isCancelling) "—" else formatEta(phase.etaSeconds),
                modifier = Modifier
                    .weight(1f)
                    .testTag("transfer_eta_stat"),
            )
            TelemetryStatCard(
                icon = Icons.Outlined.SwapVert,
                label = stringResource(R.string.transfer_transferred_label),
                value = formatByteSize(phase.bytesTransferred),
                modifier = Modifier
                    .weight(1f)
                    .testTag("transfer_bytes_stat"),
            )
        }

        // Expandable multi-file queue
        if (hasQueue) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { queueExpanded = !queueExpanded }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.transfer_queue_title),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${phase.itemIndex.coerceIn(1, phase.itemCount)}/${phase.itemCount}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = if (queueExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    AnimatedVisibility(
                        visible = queueExpanded,
                        enter = expandVertically(tween(180)) + fadeIn(tween(160)),
                        exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp)
                                .padding(bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            queueItems.forEachIndexed { idx, item ->
                                val itemNumber = idx + 1
                                val stateLabel = when {
                                    itemNumber < phase.itemIndex -> stringResource(R.string.transfer_item_done)
                                    itemNumber == phase.itemIndex -> "${phase.percent}%"
                                    else -> stringResource(R.string.transfer_item_queued)
                                }
                                QueueItemRow(
                                    item = item,
                                    isDone = itemNumber < phase.itemIndex,
                                    isActive = itemNumber == phase.itemIndex,
                                    statusText = stateLabel,
                                    progress = if (itemNumber == phase.itemIndex) smoothProgress else 0f,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Safe cancellation button (48 dp min height)
        OutlinedButton(
            onClick = onRequestCancel,
            enabled = !phase.isCancelling,
            shape = CircleShape,
            contentPadding = PaddingValues(vertical = 14.dp, horizontal = 20.dp),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = StatusError,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("transfer_cancel_button"),
        ) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (phase.isCancelling) {
                    stringResource(R.string.transfer_cancelling)
                } else {
                    stringResource(R.string.action_cancel_transfer)
                },
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/**
 * Compact determinate progress, speed, and ETA block for active browser QR downloads.
 */
@Composable
fun BrowserTransferProgressCard(
    session: BrowserShareSession,
    modifier: Modifier = Modifier,
) {
    val rawProgress = if (session.totalBytes > 0L) {
        (session.bytesSent.toFloat() / session.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val smoothProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = tween(durationMillis = 200),
        label = "browser_qr_progress",
    )
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .testTag("browser_transfer_progress_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.qr_status_downloading, formatByteSize(session.bytesSent)),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (session.totalBytes > 0L) {
                    Text(
                        text = "${(smoothProgress * 100f).toInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            DroprAnimatedProgressBar(
                progress = smoothProgress,
                isIndeterminate = session.totalBytes <= 0L,
                isActive = session.speedBytesPerSec > 0L,
                accentColor = MaterialTheme.colorScheme.primary,
                barHeight = 8.dp,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val speedText = if (session.speedBytesPerSec > 0L) {
                    stringResource(R.string.transfer_speed_per_sec, formatByteSize(session.speedBytesPerSec))
                } else {
                    stringResource(R.string.transfer_measuring)
                }
                Text(
                    text = "${stringResource(R.string.transfer_speed_label)}: $speedText",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "${stringResource(R.string.transfer_eta_label)}: ${formatEta(session.etaSeconds)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun DroprAnimatedProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    isIndeterminate: Boolean = false,
    isActive: Boolean = true,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    barHeight: Dp = 10.dp,
) {
    val infinite = rememberInfiniteTransition(label = "dropr_progress_bar")
    val shimmerOffset by infinite.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmer",
    )

    if (isIndeterminate) {
        LinearProgressIndicator(
            color = accentColor,
            trackColor = trackColor,
            modifier = modifier
                .height(barHeight)
                .clip(CircleShape),
        )
    } else {
        val clamped = progress.coerceIn(0f, 1f)
        Canvas(
            modifier = modifier
                .height(barHeight)
                .clip(CircleShape),
        ) {
            val radius = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(
                color = trackColor,
                size = size,
                cornerRadius = radius,
            )
            val fillWidth = (size.width * clamped).coerceAtLeast(if (clamped > 0f) size.height else 0f)
            if (fillWidth > 0f) {
                val fillBrush = Brush.horizontalGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.85f),
                        accentColor,
                        StatusConnected,
                    ),
                    startX = 0f,
                    endX = size.width.coerceAtLeast(1f),
                )
                drawRoundRect(
                    brush = fillBrush,
                    size = Size(fillWidth, size.height),
                    cornerRadius = radius,
                )
                if (isActive && clamped in 0.02f..0.99f) {
                    val bandWidth = size.width * 0.22f
                    val centerX = shimmerOffset * fillWidth
                    val highlightBrush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.34f),
                            Color.Transparent,
                        ),
                        start = Offset(centerX - bandWidth / 2f, 0f),
                        end = Offset(centerX + bandWidth / 2f, 0f),
                    )
                    drawRoundRect(
                        brush = highlightBrush,
                        size = Size(fillWidth, size.height),
                        cornerRadius = radius,
                    )
                }
            }
        }
    }
}

@Composable
private fun TransferStatusPill(
    icon: ImageVector,
    label: String,
    tint: Color,
) {
    Surface(
        shape = CircleShape,
        color = tint.copy(alpha = 0.14f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = tint,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun TelemetryStatCard(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun QueueItemRow(
    item: ShareItem,
    isDone: Boolean,
    isActive: Boolean,
    statusText: String,
    progress: Float,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isActive) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.09f)
                } else {
                    Color.Transparent
                },
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = if (isDone) Icons.Outlined.CheckCircle else fileTypeIcon(item.displayName, item.mimeType),
                contentDescription = null,
                tint = when {
                    isDone -> StatusConnected
                    isActive -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formatByteSize(item.sizeBytes),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                color = when {
                    isDone -> StatusConnected
                    isActive -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        if (isActive) {
            DroprAnimatedProgressBar(
                progress = progress,
                isIndeterminate = item.sizeBytes <= 0L,
                isActive = false,
                barHeight = 4.dp,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun fileTypeIcon(fileName: String, mimeType: String?): ImageVector {
    val mime = mimeType?.lowercase().orEmpty()
    val ext = fileName.substringAfterLast('.', "").lowercase()
    return when {
        mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "heic") ->
            Icons.Outlined.Image
        mime.startsWith("video/") || ext in setOf("mp4", "mkv", "mov", "webm", "avi") ->
            Icons.Outlined.VideoFile
        mime.startsWith("audio/") || ext in setOf("mp3", "wav", "flac", "ogg", "m4a") ->
            Icons.Outlined.AudioFile
        ext in setOf("zip", "rar", "7z", "tar", "gz") || mime.contains("zip") ->
            Icons.Outlined.FolderZip
        mime.startsWith("text/") || mime == "application/pdf" || ext in setOf("pdf", "txt", "md", "doc", "docx", "csv") ->
            Icons.Outlined.Description
        else -> Icons.Outlined.InsertDriveFile
    }
}
