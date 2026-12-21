package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Mouse
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.labs.InstalledAppEntry
import com.example.core.transfer.DiscoveredDevice
import com.example.core.transfer.ShareItem
import com.example.ui.screens.labs.ApkExtractorToolView
import com.example.ui.screens.labs.AutoPhotoDropToolView
import com.example.ui.screens.labs.ClipboardSyncToolView
import com.example.ui.screens.labs.DiagnosticsToolView
import com.example.ui.screens.labs.DropPrepToolView
import com.example.ui.screens.labs.LanSpeedTestToolView
import com.example.ui.screens.labs.MiniLanDriveToolView
import com.example.ui.screens.labs.OfflineQrToolView
import com.example.ui.screens.labs.PcRemoteToolView
import com.example.ui.screens.labs.RoomChatToolView
import com.example.ui.screens.labs.RoomToolView
import com.example.ui.screens.labs.ScanToPcToolView
import com.example.ui.screens.labs.WifiQrToolView

/**
 * Labs Hub tools (core 4 + 9 new proposals; explicitly excludes #8 Local Vault).
 */
private enum class LabTool(val titleRes: Int, val descRes: Int, val icon: ImageVector, val tag: String) {
    ROOM(R.string.labs_tool_room, R.string.labs_tool_room_desc, Icons.Outlined.Groups, "labs_room"),
    APK(R.string.labs_tool_apk, R.string.labs_tool_apk_desc, Icons.Outlined.Apps, "labs_apk"),
    QR_GEN(R.string.labs_tool_qr, R.string.labs_tool_qr_desc, Icons.Outlined.QrCode2, "labs_qr"),
    DIAG(R.string.labs_tool_diag, R.string.labs_tool_diag_desc, Icons.Outlined.NetworkCheck, "labs_diag"),

    CLIPBOARD(R.string.labs_tool_clipboard, R.string.labs_tool_clipboard_desc, Icons.Outlined.ContentPaste, "labs_clipboard"),
    ROOM_CHAT(R.string.labs_tool_chat, R.string.labs_tool_chat_desc, Icons.AutoMirrored.Outlined.Chat, "labs_chat"),
    PC_REMOTE(R.string.labs_tool_remote, R.string.labs_tool_remote_desc, Icons.Outlined.Mouse, "labs_remote"),
    SCAN_PC(R.string.labs_tool_scan, R.string.labs_tool_scan_desc, Icons.Outlined.DocumentScanner, "labs_scan"),
    WIFI_QR(R.string.labs_tool_wifi_qr, R.string.labs_tool_wifi_qr_desc, Icons.Outlined.Wifi, "labs_wifi_qr"),
    AUTO_DROP(R.string.labs_tool_autodrop, R.string.labs_tool_autodrop_desc, Icons.Outlined.PhotoLibrary, "labs_autodrop"),
    SPEEDTEST(R.string.labs_tool_speedtest, R.string.labs_tool_speedtest_desc, Icons.Outlined.Speed, "labs_speedtest"),
    MINI_DRIVE(R.string.labs_tool_drive, R.string.labs_tool_drive_desc, Icons.Outlined.CloudUpload, "labs_drive"),
    DROP_PREP(R.string.labs_tool_prep, R.string.labs_tool_prep_desc, Icons.Outlined.FolderZip, "labs_prep"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabsDialog(
    activeRoomCode: String?,
    discoveredDevices: List<DiscoveredDevice>,
    droprId: String,
    fullFingerprintHex: String,
    isWifiConnected: Boolean,
    isAwake: Boolean,
    listeningPort: Int?,
    onSetRoomCode: (String?) -> Unit,
    onShareApk: (InstalledAppEntry) -> Unit,
    onShareItems: (List<ShareItem>) -> Unit = {},
    onOpenRoomSend: () -> Unit,
    onSendTextNote: (String) -> Unit,
    onRescanPeers: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    var activeTool by remember { mutableStateOf<LabTool?>(null) }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target -> target != SheetValue.Hidden },
    )

    val handleBack = {
        if (activeTool != null) activeTool = null else onDismiss()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        sheetMaxWidth = 560.dp,
    ) {
        BackHandler(onBack = handleBack)

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            val sheetHeight = if (maxHeight < 600.dp && maxHeight > 0.dp) {
                (maxHeight - 16.dp).coerceAtLeast(400.dp)
            } else {
                600.dp
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(sheetHeight),
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (activeTool != null) {
                        IconButton(
                            onClick = { activeTool = null },
                            modifier = Modifier.testTag("labs_back_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.labs_back_to_hub),
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Science,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    Text(
                        text = stringResource(activeTool?.titleRes ?: R.string.labs_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    if (activeTool == null) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = stringResource(R.string.labs_badge_beta),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("labs_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Body
                AnimatedContent(
                    targetState = activeTool,
                    transitionSpec = {
                        val forward = targetState != null && initialState == null
                        val dir = if (forward) 1 else -1
                        (slideInHorizontally(tween(220)) { it / 5 * dir } + fadeIn(tween(180))) togetherWith
                            (slideOutHorizontally(tween(160)) { -it / 5 * dir } + fadeOut(tween(120)))
                    },
                    label = "labs_tool_transition",
                    modifier = Modifier.weight(1f),
                ) { tool ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp)
                            .padding(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (tool == null) {
                            val coreTools = listOf(LabTool.ROOM, LabTool.APK, LabTool.QR_GEN, LabTool.DIAG)
                            val newTools = listOf(
                                LabTool.CLIPBOARD,
                                LabTool.ROOM_CHAT,
                                LabTool.PC_REMOTE,
                                LabTool.SCAN_PC,
                                LabTool.WIFI_QR,
                                LabTool.AUTO_DROP,
                                LabTool.SPEEDTEST,
                                LabTool.MINI_DRIVE,
                                LabTool.DROP_PREP,
                            )

                            SectionTitle(stringResource(R.string.labs_section_core))
                            ToolGrid(tools = coreTools, onSelect = { activeTool = it })

                            Spacer(Modifier.height(4.dp))
                            SectionTitle(stringResource(R.string.labs_section_new))
                            ToolGrid(tools = newTools, onSelect = { activeTool = it })
                        } else {
                            when (tool) {
                                LabTool.ROOM -> RoomToolView(
                                    activeRoomCode = activeRoomCode,
                                    discoveredDevices = discoveredDevices,
                                    onSetRoomCode = onSetRoomCode,
                                    onOpenRoomSend = onOpenRoomSend,
                                    onRescanPeers = onRescanPeers,
                                )
                                LabTool.APK -> ApkExtractorToolView(onShareApk = onShareApk)
                                LabTool.QR_GEN -> OfflineQrToolView(onSendTextNote = onSendTextNote)
                                LabTool.DIAG -> DiagnosticsToolView(
                                    droprId = droprId,
                                    fullFingerprintHex = fullFingerprintHex,
                                    isWifiConnected = isWifiConnected,
                                    isAwake = isAwake,
                                    listeningPort = listeningPort,
                                    peerCount = discoveredDevices.size,
                                )
                                LabTool.CLIPBOARD -> ClipboardSyncToolView(onSendTextNote = onSendTextNote)
                                LabTool.ROOM_CHAT -> RoomChatToolView(
                                    activeRoomCode = activeRoomCode,
                                    peersInRoomCount = discoveredDevices.count {
                                        !activeRoomCode.isNullOrBlank() && it.roomCode == activeRoomCode
                                    },
                                    onOpenRoomSetup = { activeTool = LabTool.ROOM },
                                    onSendTextNote = onSendTextNote,
                                )
                                LabTool.PC_REMOTE -> PcRemoteToolView(onSendCommand = onSendTextNote)
                                LabTool.SCAN_PC -> ScanToPcToolView(onShareItems = onShareItems)
                                LabTool.WIFI_QR -> WifiQrToolView()
                                LabTool.AUTO_DROP -> AutoPhotoDropToolView(onShareItems = onShareItems)
                                LabTool.SPEEDTEST -> LanSpeedTestToolView()
                                LabTool.MINI_DRIVE -> MiniLanDriveToolView(isWifiConnected = isWifiConnected)
                                LabTool.DROP_PREP -> DropPrepToolView(onShareItems = onShareItems)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 2.dp),
    )
}

@Composable
private fun ToolGrid(
    tools: List<LabTool>,
    onSelect: (LabTool) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tools.chunked(2).forEach { rowTools ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowTools.forEach { tool ->
                    ToolCard(
                        tool = tool,
                        onClick = { onSelect(tool) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (rowTools.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ToolCard(
    tool: LabTool,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag(tool.tag),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = tool.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(19.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(tool.titleRes),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(tool.descRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
