package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.storage.ReceivedFileEntity
import com.example.core.transfer.formatByteSize
import com.example.ui.components.DroprModalSheet
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

/**
 * Received files history styled to match the Settings screen design language:
 * surfaceContainer 26.dp cards, tinted rounded-square icon badges, subtle dividers,
 * inset location rows, and crisp pill actions.
 */
@Composable
fun ReceivedScreen(
    files: List<ReceivedFileEntity>,
    onOpenFile: (ReceivedFileEntity) -> Unit,
    onShowInFolder: (String) -> Unit,
    onDeleteRecords: (List<Long>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showConfirmDelete by remember { mutableStateOf(false) }

    val todayLabel = stringResource(R.string.group_today)
    val yesterdayLabel = stringResource(R.string.group_yesterday)

    val grouped = remember(files, todayLabel, yesterdayLabel) {
        files.groupBy { dayGroupLabel(it.receivedAtMs, todayLabel, yesterdayLabel) }
    }

    BackHandler(enabled = selectionMode && !showConfirmDelete) {
        selectionMode = false
        selectedIds = emptySet()
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.received_title),
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    if (files.isNotEmpty()) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = stringResource(R.string.received_count_badge, files.size),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
                if (files.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AnimatedVisibility(
                            visible = selectionMode && selectedIds.isNotEmpty(),
                            enter = fadeIn(),
                            exit = fadeOut(),
                        ) {
                            TextButton(
                                onClick = { showConfirmDelete = true },
                                modifier = Modifier.testTag("delete_selected_records_button"),
                            ) {
                                Text(
                                    text = stringResource(R.string.action_remove_records, selectedIds.size),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        TextButton(
                            onClick = {
                                selectionMode = !selectionMode
                                if (!selectionMode) selectedIds = emptySet()
                            },
                            modifier = Modifier.testTag("toggle_select_mode_button"),
                        ) {
                            Text(
                                text = if (selectionMode) {
                                    stringResource(R.string.action_done)
                                } else {
                                    stringResource(R.string.action_select)
                                }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            if (files.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(26.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FolderOpen,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            Text(
                                text = stringResource(R.string.received_empty),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = stringResource(R.string.received_empty_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 28.dp),
                ) {
                    grouped.forEach { (group, groupFiles) ->
                        item(key = "header_$group") {
                            Text(
                                text = group,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 4.dp),
                            )
                        }
                        items(groupFiles, key = { it.id }) { file ->
                            val isSelected = file.id in selectedIds
                            ReceivedFileCard(
                                file = file,
                                selectionMode = selectionMode,
                                isSelected = isSelected,
                                onToggleSelect = {
                                    selectedIds = if (isSelected) {
                                        selectedIds - file.id
                                    } else {
                                        selectedIds + file.id
                                    }
                                },
                                onOpen = { onOpenFile(file) },
                                onShowInFolder = { onShowInFolder(file.savedLocationLabel) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showConfirmDelete) {
        DroprModalSheet(
            title = stringResource(R.string.dialog_remove_records_title),
            icon = Icons.Outlined.DeleteOutline,
            accentColor = MaterialTheme.colorScheme.error,
            onDismiss = { showConfirmDelete = false },
        ) {
            Text(
                text = stringResource(R.string.dialog_remove_records_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { showConfirmDelete = false },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                Button(
                    onClick = {
                        val toDelete = selectedIds.toList()
                        selectedIds = emptySet()
                        selectionMode = false
                        showConfirmDelete = false
                        if (toDelete.isNotEmpty()) {
                            onDeleteRecords(toDelete)
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("confirm_remove_records_button"),
                ) {
                    Text(stringResource(R.string.action_remove_records, selectedIds.size))
                }
            }
        }
    }
}

@Composable
private fun ReceivedFileCard(
    file: ReceivedFileEntity,
    selectionMode: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onOpen: () -> Unit,
    onShowInFolder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val icon = when {
        file.mimeType.startsWith("image/") -> Icons.Outlined.Image
        file.mimeType.startsWith("video/") -> Icons.Outlined.VideoFile
        file.mimeType.startsWith("audio/") -> Icons.Outlined.AudioFile
        file.mimeType.contains("zip") || file.fileName.substringAfterLast('.', "").lowercase() in setOf("zip", "rar", "7z", "tar", "gz") ->
            Icons.Outlined.FolderZip
        file.mimeType.startsWith("text/") || file.mimeType == "application/pdf" ->
            Icons.Outlined.Description
        else -> Icons.Outlined.InsertDriveFile
    }
    val timeStr = remember(file.receivedAtMs) {
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(file.receivedAtMs))
    }

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (selectionMode) Modifier.clickable(onClick = onToggleSelect) else Modifier
            )
            .testTag("received_file_card_${file.id}"),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(visible = selectionMode) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = isSelected,
                            onCheckedChange = { onToggleSelect() },
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                }
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.fileName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${file.senderName} · $timeStr · ${formatByteSize(file.sizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Inset saved-location tile matching Settings' storage folder row
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = file.savedLocationLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (!selectionMode) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onShowInFolder,
                        modifier = Modifier.testTag("show_folder_button_${file.id}"),
                    ) {
                        Text(stringResource(R.string.action_show_in_folder))
                    }
                    Spacer(Modifier.width(6.dp))
                    FilledTonalButton(
                        onClick = onOpen,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("open_file_button_${file.id}"),
                    ) {
                        Text(stringResource(R.string.action_open))
                    }
                }
            }
        }
    }
}

private fun dayGroupLabel(timestampMs: Long, today: String, yesterday: String): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val sameYear = now.get(Calendar.YEAR) == target.get(Calendar.YEAR)
    val dayDiff = now.get(Calendar.DAY_OF_YEAR) - target.get(Calendar.DAY_OF_YEAR)
    return when {
        sameYear && dayDiff == 0 -> today
        sameYear && dayDiff == 1 -> yesterday
        else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(timestampMs))
    }
}
