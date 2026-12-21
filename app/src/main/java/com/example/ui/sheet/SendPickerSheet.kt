package com.example.ui.sheet

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.core.transfer.DiscoveredDevice
import com.example.core.transfer.LocalCatalogEntry
import com.example.core.transfer.LocalCatalogFilter
import com.example.core.transfer.LocalCatalogSource
import com.example.core.transfer.LocalShareCatalog
import com.example.core.transfer.ShareItem
import com.example.core.transfer.formatByteSize
import com.example.ui.theme.StatusConnected

/**
 * Compact in-app file, image & text picker sheet styled to match Settings:
 * - Zero-permission Android Photo Picker (embedded preview across the whole phone)
 * - Zero-permission SAF document browser (pick any file from anywhere on the device)
 * - Quick local Dropr catalog (recent, received & saved folder)
 * - Text note composer with clipboard paste
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendPickerSheet(
    initialTab: Int,
    targetDeviceId: String?,
    targetDeviceName: String?,
    entries: List<LocalCatalogEntry>,
    isLoading: Boolean,
    discoveredDevices: List<DiscoveredDevice>,
    onRefresh: () -> Unit,
    onPickPhotos: (resolvedTargetId: String?) -> Unit,
    onPickDeviceFiles: (resolvedTargetId: String?) -> Unit,
    onSendItems: (items: List<ShareItem>, resolvedTargetId: String?) -> Unit,
    onSendViaBrowserQr: (items: List<ShareItem>) -> Unit,
    onSendTextNote: (text: String, resolvedTargetId: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    // mode: 0 = All, 1 = Images, 2 = Files, 3 = Text
    var selectedMode by remember(initialTab) {
        mutableIntStateOf(if (initialTab == 1) MODE_TEXT else MODE_ALL)
    }
    var searchQuery by remember { mutableStateOf("") }
    var draftText by remember { mutableStateOf("") }
    var chosenDeviceId by remember(targetDeviceId, discoveredDevices) {
        mutableStateOf(
            targetDeviceId ?: discoveredDevices.singleOrNull()?.droprId
        )
    }

    val imageCount = remember(entries) { entries.count { it.isImage } }
    val fileCount = remember(entries) { entries.count { !it.isImage } }

    val activeFilter = when (selectedMode) {
        MODE_IMAGES -> LocalCatalogFilter.IMAGES
        MODE_FILES -> LocalCatalogFilter.FILES
        else -> LocalCatalogFilter.ALL
    }

    val filteredEntries = remember(entries, activeFilter, searchQuery) {
        LocalShareCatalog.filterEntries(entries, activeFilter, searchQuery)
    }

    val selectedMap = remember { mutableStateMapOf<String, ShareItem>() }
    val selectedList = selectedMap.values.toList()
    val selectedBytes = remember(selectedList) { selectedList.sumOf { it.sizeBytes.coerceAtLeast(0L) } }

    val resolvedTargetId = targetDeviceId ?: chosenDeviceId
    val resolvedTargetName = targetDeviceName
        ?: chosenDeviceId?.let { id -> discoveredDevices.firstOrNull { it.droprId == id }?.name }

    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target -> target != SheetValue.Hidden },
    )

    ModalBottomSheet(
        onDismissRequest = { /* Keep open until explicit Close, Back, or Send */ },
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        sheetMaxWidth = 560.dp,
    ) {
        BackHandler(onBack = onDismiss)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 14.dp),
        ) {
            // Header with tinted icon badge, target status, refresh and close button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Send,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.picker_sheet_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!resolvedTargetName.isNullOrBlank()) {
                        Spacer(Modifier.height(1.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(StatusConnected, CircleShape),
                            )
                            Text(
                                text = stringResource(R.string.picker_target_device, resolvedTargetName),
                                style = MaterialTheme.typography.labelMedium,
                                color = StatusConnected,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (selectedMode != MODE_TEXT) {
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.testTag("send_picker_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.picker_refresh),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("send_picker_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Single-row compact filter chips: All | Images | Files | Text
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectedMode == MODE_ALL,
                    onClick = { selectedMode = MODE_ALL },
                    label = { Text(stringResource(R.string.picker_chip_all, entries.size), maxLines = 1) },
                    modifier = Modifier.testTag("send_picker_chip_all"),
                )
                FilterChip(
                    selected = selectedMode == MODE_IMAGES,
                    onClick = { selectedMode = MODE_IMAGES },
                    label = { Text(stringResource(R.string.picker_chip_images, imageCount), maxLines = 1) },
                    modifier = Modifier.testTag("send_picker_chip_images"),
                )
                FilterChip(
                    selected = selectedMode == MODE_FILES,
                    onClick = { selectedMode = MODE_FILES },
                    label = { Text(stringResource(R.string.picker_chip_files, fileCount), maxLines = 1) },
                    modifier = Modifier.testTag("send_picker_chip_files"),
                )
                FilterChip(
                    selected = selectedMode == MODE_TEXT,
                    onClick = { selectedMode = MODE_TEXT },
                    label = { Text(stringResource(R.string.picker_tab_text), maxLines = 1) },
                    modifier = Modifier.testTag("send_picker_chip_text"),
                )
            }

            Spacer(Modifier.height(10.dp))

            if (selectedMode == MODE_TEXT) {
                TextComposerSection(
                    draftText = draftText,
                    onDraftChange = { if (it.length <= MAX_TEXT_CHARS) draftText = it },
                )
            } else {
                // Settings-styled Android system preview pickers (whole phone, zero storage permissions)
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PickerSourceTile(
                            icon = Icons.Outlined.PhotoLibrary,
                            label = stringResource(R.string.picker_source_media),
                            subtitle = stringResource(R.string.picker_source_media_desc),
                            onClick = { onPickPhotos(resolvedTargetId) },
                            testTag = "send_picker_android_photos_button",
                            modifier = Modifier.weight(1f),
                        )
                        PickerSourceTile(
                            icon = Icons.Outlined.UploadFile,
                            label = stringResource(R.string.picker_source_storage),
                            subtitle = stringResource(R.string.picker_source_storage_desc),
                            onClick = { onPickDeviceFiles(resolvedTargetId) },
                            testTag = "send_picker_android_files_button",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                Text(
                    text = stringResource(R.string.picker_section_library),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
                )

                if (entries.size > 4) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(stringResource(R.string.picker_search_hint)) },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.action_close), modifier = Modifier.size(16.dp))
                                }
                            }
                        } else null,
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .testTag("picker_search_input"),
                    )
                }

                // Quick local Dropr catalog right below Android preview buttons
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 112.dp, max = 236.dp),
                ) {
                    when {
                        isLoading && entries.isEmpty() -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(120.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                            }
                        }
                        filteredEntries.isEmpty() -> {
                            EmptyCatalogCard(
                                hasAnyEntries = entries.isNotEmpty(),
                                onSwitchToText = { selectedMode = MODE_TEXT },
                            )
                        }
                        selectedMode == MODE_IMAGES -> {
                            ImageThumbnailGrid(
                                entries = filteredEntries,
                                selectedKeys = selectedMap.keys,
                                onToggle = { entry ->
                                    if (selectedMap.containsKey(entry.key)) {
                                        selectedMap.remove(entry.key)
                                    } else {
                                        selectedMap[entry.key] = entry.item
                                    }
                                },
                            )
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 236.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(filteredEntries, key = { it.key }) { entry ->
                                    val isChecked = selectedMap.containsKey(entry.key)
                                    CompactFileRow(
                                        entry = entry,
                                        checked = isChecked,
                                        onToggle = {
                                            if (isChecked) {
                                                selectedMap.remove(entry.key)
                                            } else {
                                                selectedMap[entry.key] = entry.item
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Inline nearby device target selector when no fixed target was passed
            if (targetDeviceId == null && discoveredDevices.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.picker_to_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    discoveredDevices.forEach { peer ->
                        val isChosen = chosenDeviceId == peer.droprId
                        FilterChip(
                            selected = isChosen,
                            onClick = { chosenDeviceId = if (isChosen) null else peer.droprId },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .background(StatusConnected, CircleShape),
                                )
                            },
                            label = { Text(peer.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.testTag("picker_peer_chip_${peer.droprId}"),
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            Spacer(Modifier.height(10.dp))

            // Pinned compact bottom action bar
            val canSendFiles = selectedMode != MODE_TEXT && selectedList.isNotEmpty()
            val canSendText = selectedMode == MODE_TEXT && draftText.isNotBlank()
            val sendEnabled = canSendFiles || canSendText

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            selectedMode == MODE_TEXT -> stringResource(R.string.picker_tab_text)
                            selectedList.isEmpty() -> stringResource(R.string.picker_none_selected)
                            else -> stringResource(R.string.picker_selected_count, selectedList.size)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (selectedMode != MODE_TEXT && selectedList.isNotEmpty() && selectedBytes > 0L) {
                        Text(
                            text = formatByteSize(selectedBytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (selectedMode == MODE_TEXT && draftText.isNotEmpty()) {
                        Text(
                            text = "${draftText.length}/$MAX_TEXT_CHARS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (selectedMode != MODE_TEXT) {
                    FilledTonalIconButton(
                        onClick = { onSendViaBrowserQr(selectedList) },
                        enabled = selectedList.isNotEmpty(),
                        modifier = Modifier.testTag("send_picker_qr_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.QrCode2,
                            contentDescription = stringResource(R.string.action_browser_qr),
                        )
                    }
                }
                Button(
                    onClick = {
                        if (selectedMode == MODE_TEXT) {
                            onSendTextNote(draftText, resolvedTargetId)
                        } else {
                            onSendItems(selectedList, resolvedTargetId)
                        }
                    },
                    enabled = sendEnabled,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    modifier = Modifier.testTag(
                        if (selectedMode == MODE_TEXT) "share_text_send_button" else "send_picker_confirm_button"
                    ),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Send,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(stringResource(R.string.action_send))
                }
            }
        }
    }
}

@Composable
private fun PickerSourceTile(
    icon: ImageVector,
    label: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TextComposerSection(
    draftText: String,
    onDraftChange: (String) -> Unit,
) {
    val context = LocalContext.current
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = draftText,
                onValueChange = onDraftChange,
                placeholder = { Text(stringResource(R.string.share_text_hint)) },
                minLines = 3,
                maxLines = 5,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("share_text_input"),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val pasted = runCatching {
                            cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                        }.getOrNull()
                        if (!pasted.isNullOrBlank()) {
                            onDraftChange(pasted.take(MAX_TEXT_CHARS))
                        }
                    },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.picker_paste_clipboard))
                }
            }
        }
    }
}

@Composable
private fun ImageThumbnailGrid(
    entries: List<LocalCatalogEntry>,
    selectedKeys: Set<String>,
    onToggle: (LocalCatalogEntry) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 236.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        gridItems(entries, key = { it.key }) { entry ->
            val checked = entry.key in selectedKeys
            ImageThumbnailCell(
                entry = entry,
                checked = checked,
                onClick = { onToggle(entry) },
            )
        }
    }
}

@Composable
private fun ImageThumbnailCell(
    entry: LocalCatalogEntry,
    checked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val imageRequest = remember(entry.item.uri) {
        entry.item.uri?.let { uri ->
            ImageRequest.Builder(context)
                .data(uri)
                .crossfade(true)
                .size(280)
                .build()
        }
    }
    val borderColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.primary else Color.Transparent,
        label = "thumb_border",
    )

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(width = if (checked) 2.5.dp else 0.dp, color = borderColor, shape = RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("picker_item_${entry.key.hashCode()}"),
    ) {
        if (imageRequest != null) {
            AsyncImage(
                model = imageRequest,
                contentDescription = entry.item.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Image,
                    contentDescription = entry.item.displayName,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp),
                )
            }
        }

        // Bottom caption scrim
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))
                    )
                )
                .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            Text(
                text = entry.item.displayName,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Selection badge
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .size(22.dp)
                .clip(CircleShape)
                .background(
                    if (checked) MaterialTheme.colorScheme.surface else Color.Black.copy(alpha = 0.35f)
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (checked) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                contentDescription = null,
                tint = if (checked) MaterialTheme.colorScheme.primary else Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun CompactFileRow(
    entry: LocalCatalogEntry,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    val context = LocalContext.current
    val containerColor by animateColorAsState(
        targetValue = if (checked) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        label = "file_row_bg",
    )
    val thumbRequest = remember(entry.item.uri, entry.isImage) {
        if (entry.isImage && entry.item.uri != null) {
            ImageRequest.Builder(context)
                .data(entry.item.uri)
                .crossfade(true)
                .size(128)
                .build()
        } else null
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onToggle)
            .testTag("picker_item_${entry.key.hashCode()}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (thumbRequest != null) MaterialTheme.colorScheme.surfaceContainerLowest
                        else MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (thumbRequest != null) {
                    AsyncImage(
                        model = thumbRequest,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = pickerFileIcon(entry.item.displayName, entry.item.mimeType),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.item.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${formatByteSize(entry.item.sizeBytes)} · ${stringResource(sourceLabelRes(entry.source))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = if (checked) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                contentDescription = null,
                tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun EmptyCatalogCard(
    hasAnyEntries: Boolean,
    onSwitchToText: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = stringResource(
                    if (hasAnyEntries) R.string.picker_empty_filtered else R.string.picker_empty_title
                ),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            if (!hasAnyEntries) {
                Text(
                    text = stringResource(R.string.picker_empty_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                OutlinedButton(
                    onClick = onSwitchToText,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(stringResource(R.string.picker_write_note_cta))
                }
            }
        }
    }
}

private fun sourceLabelRes(source: LocalCatalogSource): Int = when (source) {
    LocalCatalogSource.RECENT -> R.string.picker_source_recent
    LocalCatalogSource.RECEIVED -> R.string.picker_source_received
    LocalCatalogSource.SAVED_FOLDER -> R.string.picker_source_folder
    LocalCatalogSource.OWNED_MEDIA -> R.string.picker_source_owned_media
    LocalCatalogSource.APP_FILES -> R.string.picker_source_app_files
}

private fun pickerFileIcon(fileName: String, mimeType: String): ImageVector {
    val mime = mimeType.lowercase()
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

private const val MODE_ALL = 0
private const val MODE_IMAGES = 1
private const val MODE_FILES = 2
private const val MODE_TEXT = 3
private const val MAX_TEXT_CHARS = 8000
