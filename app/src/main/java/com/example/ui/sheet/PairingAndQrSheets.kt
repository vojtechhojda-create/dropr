package com.example.ui.sheet

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Nfc
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.transfer.BrowserServerStatus
import com.example.core.transfer.BrowserShareSession
import com.example.core.transfer.DiscoveredDevice
import com.example.core.transfer.HotspotState
import com.example.core.transfer.PendingPairingConfirmation
import com.example.core.transfer.formatByteSize
import com.example.ui.components.BrowserTransferProgressCard
import com.example.ui.components.ColorfulLoadingDots
import com.example.ui.components.DeviceShapeIcon
import com.example.ui.components.QrCodeImage
import com.example.ui.components.RadarPulseDot
import com.example.ui.theme.DroprAmber
import com.example.ui.theme.DroprCyan
import com.example.ui.theme.DroprEmerald
import com.example.ui.theme.DroprIndigo
import com.example.ui.theme.DroprViolet
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWaiting

/**
 * Simplified pairing modal sheet featuring:
 * - Instant one-tap pairing for nearby discovered devices at the top
 * - Clean QR card with Dropr ID copy, refresh, copy link, share link, and one-tap scanner
 * - One-tap clipboard paste & connect with raw IP/port collapsed under "Advanced"
 * - Offline LocalOnlyHotspot QR handoff with animated status feedback
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairingModalSheet(
    droprId: String,
    ticketUri: String,
    hotspotState: HotspotState,
    discoveredDevices: List<DiscoveredDevice> = emptyList(),
    pairedDeviceIds: Set<String> = emptySet(),
    isWifiConnected: Boolean = true,
    nfcAvailable: Boolean = false,
    onPairNearby: (DiscoveredDevice) -> Unit = {},
    onRefreshTicket: () -> Unit = {},
    onStartHotspot: () -> Unit,
    onStopHotspot: () -> Unit,
    onManualConnect: (host: String, port: Int, token: String) -> Unit,
    onConnectTicketUri: (rawUri: String, onInvalid: () -> Unit) -> Unit,
    onOpenQrScanner: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var hostInput by remember { mutableStateOf("") }
    var portInput by remember { mutableStateOf("") }
    var tokenInput by remember { mutableStateOf("") }
    var ticketInput by remember { mutableStateOf("") }
    var ticketInvalid by remember { mutableStateOf(false) }
    var showAdvancedManual by remember { mutableStateOf(false) }

    val unpairedNearby = remember(discoveredDevices, pairedDeviceIds) {
        discoveredDevices.filter { it.droprId !in pairedDeviceIds }
    }

    val readClipboardText = {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
    }

    val pairSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = pairSheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        sheetMaxWidth = 560.dp,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            val fixedPairHeight = if (maxHeight < 560.dp && maxHeight > 0.dp) {
                (maxHeight - 16.dp).coerceAtLeast(380.dp)
            } else {
                560.dp
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(fixedPairHeight),
            ) {
            // Pinned header so Close is always accessible while scrolling
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.pair_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (nfcAvailable) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Nfc,
                                contentDescription = "NFC",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "NFC",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("pair_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // One-tap nearby devices section (easiest possible pairing!)
                AnimatedVisibility(
                    visible = unpairedNearby.isNotEmpty(),
                    enter = fadeIn(tween(200)) + expandVertically(),
                    exit = fadeOut(tween(150)) + shrinkVertically(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            RadarPulseDot()
                            Text(
                                text = stringResource(R.string.pair_nearby_found_title),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = DroprEmerald,
                            )
                        }
                        unpairedNearby.forEach { dev ->
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(1.dp, DroprEmerald.copy(alpha = 0.28f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    DeviceShapeIcon(kind = dev.deviceKind, contentDescription = null)
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = dev.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = dev.droprId.take(11),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Button(
                                        onClick = { onPairNearby(dev) },
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = DroprEmerald,
                                            contentColor = Color.White,
                                        ),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier.testTag("pair_sheet_nearby_${dev.droprId}"),
                                    ) {
                                        Text(stringResource(R.string.action_pair), fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }

                // Compact live loading strip when no unpaired peers are visible yet on Wi-Fi
                AnimatedVisibility(
                    visible = unpairedNearby.isEmpty() && isWifiConnected,
                    enter = fadeIn(tween(180)) + expandVertically(),
                    exit = fadeOut(tween(140)) + shrinkVertically(),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            ColorfulLoadingDots(dotSize = 5.5.dp, tint = DroprCyan)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.devices_searching_title),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Segmented mode switcher with crisp short labels
                val tabs = listOf(
                    stringResource(R.string.pair_tab_qr_short),
                    stringResource(R.string.pair_tab_manual_short),
                    stringResource(R.string.pair_tab_hotspot_short),
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    tabs.forEachIndexed { idx, label ->
                        SegmentedButton(
                            selected = tab == idx,
                            onClick = { tab = idx },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = tabs.size),
                        ) {
                            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        val direction = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(tween(220)) { it / 4 * direction } + fadeIn(tween(220))) togetherWith
                            (slideOutHorizontally(tween(160)) { -it / 4 * direction } + fadeOut(tween(140)))
                    },
                    label = "pairing_tab_transition",
                ) { activeTab ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        when (activeTab) {
                            0 -> {
                                // Primary one-tap scanner action right up front
                                Button(
                                    onClick = onOpenQrScanner,
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(vertical = 13.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("pair_open_scanner_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.QrCodeScanner,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.qr_scanner_action),
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }

                                Spacer(Modifier.height(14.dp))

                                // Clean tonal card framing the QR code & Dropr ID
                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    border = BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(18.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        if (ticketUri.isNotBlank()) {
                                            QrCodeImage(
                                                payload = ticketUri,
                                                contentDescription = stringResource(R.string.pair_title),
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .size(200.dp)
                                                    .clip(RoundedCornerShape(18.dp))
                                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    ColorfulLoadingDots(dotSize = 9.dp)
                                                    Text(
                                                        text = stringResource(R.string.pair_qr_generating),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                        }

                                        Spacer(Modifier.height(12.dp))

                                        // Tappable Dropr ID chip to copy quickly
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .clickable {
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                    if (cm != null && runCatching {
                                                            cm.setPrimaryClip(ClipData.newPlainText("Dropr ID", droprId))
                                                        }.isSuccess
                                                    ) {
                                                        Toast.makeText(context, R.string.pair_id_copied, Toast.LENGTH_SHORT).show()
                                                    }
                                                },
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = droprId,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                                Icon(
                                                    imageVector = Icons.Outlined.ContentCopy,
                                                    contentDescription = stringResource(R.string.pair_id_copied),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(15.dp),
                                                )
                                            }
                                        }

                                        if (ticketUri.isNotBlank()) {
                                            Spacer(Modifier.height(14.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                FilledTonalButton(
                                                    onClick = {
                                                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                            type = "text/plain"
                                                            putExtra(Intent.EXTRA_TEXT, ticketUri)
                                                        }
                                                        runCatching {
                                                            context.startActivity(
                                                                Intent.createChooser(sendIntent, context.getString(R.string.pair_share_link))
                                                            )
                                                        }
                                                    },
                                                    shape = CircleShape,
                                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                                    modifier = Modifier.weight(1f),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Share,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(17.dp),
                                                    )
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(stringResource(R.string.pair_share_link), maxLines = 1)
                                                }
                                                FilledTonalIconButton(
                                                    onClick = {
                                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                        if (cm != null && runCatching {
                                                                cm.setPrimaryClip(ClipData.newPlainText("Dropr Pair Link", ticketUri))
                                                            }.isSuccess
                                                        ) {
                                                            Toast.makeText(context, R.string.pair_link_copied, Toast.LENGTH_SHORT).show()
                                                        }
                                                    },
                                                    modifier = Modifier.size(48.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.ContentCopy,
                                                        contentDescription = stringResource(R.string.pair_copy_link),
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                                FilledTonalIconButton(
                                                    onClick = onRefreshTicket,
                                                    modifier = Modifier.size(48.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Refresh,
                                                        contentDescription = stringResource(R.string.pair_refresh_qr),
                                                        modifier = Modifier.size(19.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            1 -> {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    // One-tap paste & connect button!
                                    Button(
                                        onClick = {
                                            val clip = readClipboardText()
                                            if (clip.isEmpty()) {
                                                Toast.makeText(context, R.string.pair_clipboard_empty, Toast.LENGTH_SHORT).show()
                                            } else {
                                                ticketInput = clip
                                                ticketInvalid = false
                                                onConnectTicketUri(clip) {
                                                    ticketInvalid = true
                                                }
                                            }
                                        },
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(vertical = 13.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("pair_paste_clipboard_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentPaste,
                                            contentDescription = null,
                                            modifier = Modifier.size(19.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.pair_paste_and_connect),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    OutlinedTextField(
                                        value = ticketInput,
                                        onValueChange = {
                                            ticketInput = it
                                            ticketInvalid = false
                                        },
                                        label = { Text(stringResource(R.string.pair_paste_label)) },
                                        placeholder = { Text(stringResource(R.string.pair_paste_hint)) },
                                        isError = ticketInvalid,
                                        supportingText = if (ticketInvalid) {
                                            { Text(stringResource(R.string.pair_paste_invalid)) }
                                        } else null,
                                        trailingIcon = {
                                            IconButton(
                                                onClick = {
                                                    val clip = readClipboardText()
                                                    if (clip.isNotEmpty()) {
                                                        ticketInput = clip
                                                        ticketInvalid = false
                                                    } else {
                                                        Toast.makeText(context, R.string.pair_clipboard_empty, Toast.LENGTH_SHORT).show()
                                                    }
                                                },
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.ContentPaste,
                                                    contentDescription = stringResource(R.string.picker_paste_clipboard),
                                                )
                                            }
                                        },
                                        shape = RoundedCornerShape(16.dp),
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("pair_paste_ticket_input"),
                                    )

                                    FilledTonalButton(
                                        onClick = {
                                            onConnectTicketUri(ticketInput) { ticketInvalid = true }
                                        },
                                        enabled = ticketInput.isNotBlank(),
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(vertical = 12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("pair_connect_ticket_button"),
                                    ) {
                                        Text(stringResource(R.string.pair_connect))
                                    }

                                    // Collapse intimidating IP/Port/Token fields behind an expandable toggle
                                    Surface(
                                        shape = RoundedCornerShape(18.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(18.dp))
                                                    .clickable { showAdvancedManual = !showAdvancedManual }
                                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.pair_advanced_manual),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                Icon(
                                                    imageVector = if (showAdvancedManual) {
                                                        Icons.Outlined.ExpandLess
                                                    } else {
                                                        Icons.Outlined.ExpandMore
                                                    },
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            AnimatedVisibility(
                                                visible = showAdvancedManual,
                                                enter = expandVertically(tween(220)) + fadeIn(tween(180)),
                                                exit = shrinkVertically(tween(180)) + fadeOut(tween(120)),
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp)
                                                        .padding(bottom = 14.dp),
                                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    ) {
                                                        OutlinedTextField(
                                                            value = hostInput,
                                                            onValueChange = { hostInput = it },
                                                            label = { Text(stringResource(R.string.pair_manual_host)) },
                                                            shape = RoundedCornerShape(14.dp),
                                                            singleLine = true,
                                                            modifier = Modifier.weight(1.7f),
                                                        )
                                                        OutlinedTextField(
                                                            value = portInput,
                                                            onValueChange = { portInput = it.filter(Char::isDigit) },
                                                            label = { Text(stringResource(R.string.pair_manual_port)) },
                                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                            shape = RoundedCornerShape(14.dp),
                                                            singleLine = true,
                                                            modifier = Modifier.weight(1f),
                                                        )
                                                    }
                                                    OutlinedTextField(
                                                        value = tokenInput,
                                                        onValueChange = { tokenInput = it },
                                                        label = { Text(stringResource(R.string.pair_manual_token)) },
                                                        shape = RoundedCornerShape(14.dp),
                                                        singleLine = true,
                                                        modifier = Modifier.fillMaxWidth(),
                                                    )
                                                    Button(
                                                        onClick = {
                                                            val port = portInput.trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: return@Button
                                                            val host = hostInput.trim()
                                                            val token = tokenInput.trim()
                                                            if (host.isNotEmpty() && token.isNotEmpty()) {
                                                                onManualConnect(host, port, token)
                                                            }
                                                        },
                                                        enabled = hostInput.isNotBlank() &&
                                                            (portInput.trim().toIntOrNull() in 1..65535) &&
                                                            tokenInput.isNotBlank(),
                                                        shape = CircleShape,
                                                        contentPadding = PaddingValues(vertical = 12.dp),
                                                        modifier = Modifier.fillMaxWidth(),
                                                    ) {
                                                        Text(stringResource(R.string.pair_connect))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            2 -> {
                                Surface(
                                    shape = CircleShape,
                                    color = DroprAmber.copy(alpha = 0.16f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.WifiTethering,
                                            contentDescription = null,
                                            tint = DroprAmber,
                                            modifier = Modifier.size(17.dp),
                                        )
                                        Text(
                                            text = stringResource(R.string.sheet_offline_hotspot_no_data_badge),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = DroprAmber,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(16.dp))
                                when {
                                    hotspotState.isActive && hotspotState.ticket != null -> {
                                        Surface(
                                            shape = RoundedCornerShape(24.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainer,
                                            border = BorderStroke(
                                                1.dp,
                                                StatusConnected.copy(alpha = 0.35f),
                                            ),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(18.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                            ) {
                                                QrCodeImage(
                                                    payload = hotspotState.ticket.toUriString(),
                                                    contentDescription = stringResource(R.string.pair_tab_hotspot),
                                                )
                                                Spacer(Modifier.height(12.dp))
                                                Surface(
                                                    shape = CircleShape,
                                                    color = StatusConnected.copy(alpha = 0.14f),
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    ) {
                                                        RadarPulseDot()
                                                        Text(
                                                            text = stringResource(
                                                                R.string.pair_hotspot_active,
                                                                hotspotState.secondsRemaining,
                                                            ),
                                                            style = MaterialTheme.typography.labelLarge,
                                                            color = StatusConnected,
                                                        )
                                                    }
                                                }
                                                Spacer(Modifier.height(14.dp))
                                                OutlinedButton(
                                                    onClick = onStopHotspot,
                                                    shape = CircleShape,
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) {
                                                    Text(stringResource(R.string.pair_stop_hotspot))
                                                }
                                            }
                                        }
                                    }
                                    hotspotState.isStarting -> {
                                        Column(
                                            modifier = Modifier.padding(vertical = 24.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            CircularProgressIndicator(modifier = Modifier.size(32.dp))
                                            Text(
                                                text = stringResource(R.string.pair_hotspot_starting),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    hotspotState.errorReasonCode != null -> {
                                        Text(
                                            text = stringResource(R.string.pair_hotspot_error),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = StatusError,
                                            textAlign = TextAlign.Center,
                                        )
                                        Spacer(Modifier.height(12.dp))
                                        Button(
                                            onClick = onStartHotspot,
                                            shape = CircleShape,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(stringResource(R.string.pair_start_hotspot))
                                        }
                                    }
                                    else -> {
                                        Button(
                                            onClick = onStartHotspot,
                                            shape = CircleShape,
                                            contentPadding = PaddingValues(vertical = 14.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("start_hotspot_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.WifiTethering,
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(stringResource(R.string.pair_start_hotspot))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

/** Displays the mutual 6-digit SHA-256 verification code required before persisting a peer. */
@Composable
fun PairingCodeConfirmDialog(
    confirmation: PendingPairingConfirmation,
    onRespond: (Boolean) -> Unit,
) {
    com.example.ui.components.DroprModalSheet(
        title = stringResource(R.string.pair_confirm_title),
        icon = Icons.Outlined.QrCode2,
        dismissOnOutsideTap = false,
        onDismiss = { onRespond(false) },
    ) {
        Text(
            text = stringResource(R.string.pair_confirm_body, confirmation.peerName),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                confirmation.sixDigitCode.chunked(3).forEach { group ->
                    Text(
                        text = group,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        letterSpacing = 4.sp,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = { onRespond(false) },
                shape = CircleShape,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.action_decline))
            }
            Button(
                onClick = { onRespond(true) },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DroprEmerald,
                    contentColor = Color.White,
                ),
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.action_accept), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Temporary local HTTP browser QR share sheet (10 min timeout, unencrypted Wi-Fi warning). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserQrModalSheet(
    session: BrowserShareSession,
    onPickPhotos: () -> Unit,
    onPickFiles: () -> Unit,
    onStopSharing: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current

    val qrSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = qrSheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        sheetMaxWidth = 560.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.qr_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.qr_warning),
                    style = MaterialTheme.typography.bodyMedium,
                    color = StatusWaiting,
                    modifier = Modifier.padding(14.dp),
                )
            }
            Spacer(Modifier.height(16.dp))

            when (session.status) {
                BrowserServerStatus.SERVING, BrowserServerStatus.DOWNLOADING -> {
                    val url = session.shareUrl
                    if (url != null) {
                        QrCodeImage(
                            payload = url,
                            contentDescription = stringResource(R.string.qr_title),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "${session.displayTitle} · ${formatByteSize(session.totalBytes)}",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    val mm = session.secondsRemaining / 60
                    val ss = session.secondsRemaining % 60
                    Text(
                        text = stringResource(R.string.qr_expires_in, "%d:%02d".format(mm, ss)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = StatusConnected,
                    )
                    if (session.status == BrowserServerStatus.DOWNLOADING) {
                        Spacer(Modifier.height(10.dp))
                        BrowserTransferProgressCard(session = session)
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (url != null) {
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    if (cm != null && runCatching {
                                            cm.setPrimaryClip(ClipData.newPlainText("Dropr Link", url))
                                        }.isSuccess
                                    ) {
                                        Toast.makeText(context, R.string.qr_copy_link, Toast.LENGTH_SHORT).show()
                                    }
                                },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.qr_copy_link))
                            }
                        }
                        Button(
                            onClick = onStopSharing,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.action_close))
                        }
                    }
                }

                BrowserServerStatus.COMPLETED -> {
                    Text(
                        text = stringResource(R.string.qr_status_completed),
                        style = MaterialTheme.typography.titleMedium,
                        color = StatusConnected,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(onClick = onPickPhotos, shape = CircleShape, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.qr_pick_photos))
                        }
                        Button(onClick = onPickFiles, shape = CircleShape, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.qr_pick_files))
                        }
                    }
                }

                BrowserServerStatus.EXPIRED -> {
                    Text(
                        text = stringResource(R.string.qr_status_expired),
                        style = MaterialTheme.typography.titleMedium,
                        color = StatusWaiting,
                    )
                    Spacer(Modifier.height(16.dp))
                    PickerRow(onPickPhotos, onPickFiles)
                }

                BrowserServerStatus.ERROR_TOO_LARGE -> {
                    Text(
                        text = stringResource(R.string.qr_error_too_large),
                        style = MaterialTheme.typography.bodyLarge,
                        color = StatusError,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    PickerRow(onPickPhotos, onPickFiles)
                }

                BrowserServerStatus.ERROR_NO_WIFI -> {
                    Text(
                        text = stringResource(R.string.qr_error_no_wifi),
                        style = MaterialTheme.typography.bodyLarge,
                        color = StatusError,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    PickerRow(onPickPhotos, onPickFiles)
                }

                else -> {
                    PickerRow(onPickPhotos, onPickFiles)
                }
            }
        }
    }
}

@Composable
private fun PickerRow(
    onPickPhotos: () -> Unit,
    onPickFiles: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedButton(
            onClick = onPickPhotos,
            shape = CircleShape,
            contentPadding = PaddingValues(vertical = 14.dp),
            modifier = Modifier
                .weight(1f)
                .testTag("qr_pick_photos_button"),
        ) {
            Text(stringResource(R.string.qr_pick_photos))
        }
        Button(
            onClick = onPickFiles,
            shape = CircleShape,
            contentPadding = PaddingValues(vertical = 14.dp),
            modifier = Modifier
                .weight(1f)
                .testTag("qr_pick_files_button"),
        ) {
            Text(stringResource(R.string.qr_pick_files))
        }
    }
}
