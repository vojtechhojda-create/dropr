package com.example.ui.sheet

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Nfc
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.storage.PairedDeviceEntity
import com.example.core.transfer.BrowserServerStatus
import com.example.core.transfer.BrowserShareSession
import com.example.core.transfer.DiscoveredDevice
import com.example.core.transfer.HotspotState
import com.example.core.transfer.PendingPairingConfirmation
import com.example.core.transfer.ShareItem
import com.example.core.transfer.TransferOutcome
import com.example.core.transfer.TransferPhase
import com.example.core.transfer.TransferRoute
import com.example.core.transfer.TransferStateMachine
import com.example.core.transfer.formatByteSize
import com.example.ui.components.AnimatedOutcomeBadge
import com.example.ui.components.BrowserTransferProgressCard
import com.example.ui.components.DeviceShapeIcon
import com.example.ui.components.DroprAnimatedProgressBar
import com.example.ui.components.DroprBrandMark
import com.example.ui.components.DroprMarkMode
import com.example.ui.components.FileTransferView
import com.example.ui.components.QrCodeImage
import com.example.ui.components.RadarPulseDot
import com.example.ui.components.SearchingLoadingAnimation
import com.example.ui.components.StatusDotLabel
import com.example.ui.theme.DroprAmber
import com.example.ui.theme.DroprCyan
import com.example.ui.theme.DroprEmerald
import com.example.ui.theme.DroprIndigo
import com.example.ui.theme.DroprViolet
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWaiting

/**
 * Single modal bottom sheet for sending (live discovered devices, Android Share handoff,
 * one-tap QR web share), incoming accept/decline, active transfer progress, and result.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DroprBottomSheet(
    phase: TransferPhase,
    shareItems: List<ShareItem>,
    discoveredDevices: List<DiscoveredDevice>,
    pairedDevices: List<PairedDeviceEntity>,
    browserSession: BrowserShareSession,
    isWifiConnected: Boolean = true,
    hotspotState: HotspotState = HotspotState(),
    nfcAvailable: Boolean = false,
    onSelectRoute: (TransferRoute) -> Unit,
    onRescanNearby: () -> Unit,
    onOpenBrowserQrShare: () -> Unit,
    onBackFromQrToDevices: () -> Unit,
    onOpenQrScanner: () -> Unit = {},
    onStartHotspot: () -> Unit = {},
    onStopHotspot: () -> Unit = {},
    onSelectDevice: (DiscoveredDevice) -> Unit,
    onSendToAll: (List<DiscoveredDevice>) -> Unit = {},
    onAcceptIncoming: (isKnownSender: Boolean) -> Unit,
    onDeclineIncoming: () -> Unit,
    onCancelTransfer: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onOpenReceived: (uri: String, mime: String) -> Unit,
    onShowFolder: (label: String) -> Unit,
    onShareViaAndroid: () -> Unit = {},
    onShareReceived: (uri: String, mime: String, fileName: String) -> Unit = { _, _, _ -> },
    pairingConfirmation: PendingPairingConfirmation? = null,
    onRespondPairing: (Boolean) -> Unit = {},
) {
    if (phase is TransferPhase.Idle && pairingConfirmation == null) return

    var showCancelConfirm by remember { mutableStateOf(false) }
    var filterPairedOnly by remember { mutableStateOf(false) }
    val isTransferring = phase is TransferPhase.Transferring

    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target ->
            // Prevent accidental swipe/outside-tap close; require explicit Close/Back action
            target != SheetValue.Hidden
        },
    )

    val handleBack = {
        when {
            pairingConfirmation != null -> onRespondPairing(false)
            phase is TransferPhase.Transferring -> showCancelConfirm = true
            phase == TransferPhase.BrowserQrSharing -> onBackFromQrToDevices()
            phase is TransferPhase.WaitingAcceptance -> {
                if (phase.isIncoming) onDeclineIncoming() else onCancelTransfer()
            }
            else -> onDismiss()
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            // Keep sheet open on outside tap / drag; explicit button or Back handles dismissal safely
            if (isTransferring) {
                showCancelConfirm = true
            }
        },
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
            val fixedSheetHeight = if (maxHeight < 540.dp && maxHeight > 0.dp) {
                (maxHeight - 16.dp).coerceAtLeast(360.dp)
            } else {
                540.dp
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(fixedSheetHeight),
            ) {
            // 1. Pinned compact header bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val headerTitle = when {
                    pairingConfirmation != null -> stringResource(
                        if (pairingConfirmation.isIncoming) R.string.sheet_pair_incoming_title
                        else R.string.sheet_pair_outgoing_title
                    )
                    phase is TransferPhase.SelectingDevice -> stringResource(R.string.sheet_discovered_title)
                    phase == TransferPhase.BrowserQrSharing -> stringResource(R.string.qr_title)
                    phase is TransferPhase.ChoosingRoute -> stringResource(R.string.sheet_choose_route)
                    phase is TransferPhase.WaitingAcceptance && phase.isIncoming -> stringResource(R.string.sheet_incoming_title)
                    phase is TransferPhase.Transferring -> stringResource(R.string.notif_active_title)
                    else -> ""
                }
                if (headerTitle.isNotEmpty()) {
                    Text(
                        text = headerTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }

                if (pairingConfirmation == null && phase is TransferPhase.SelectingDevice) {
                    if (nfcAvailable) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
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

                    if (phase.isScanning) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                RadarPulseDot()
                                Text(
                                    text = "${phase.secondsRemaining}s",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        FilledTonalIconButton(
                            onClick = onRescanNearby,
                            modifier = Modifier.testTag("sheet_rescan_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = stringResource(R.string.sheet_rescan),
                            )
                        }
                    }
                }

                IconButton(
                    onClick = handleBack,
                    modifier = Modifier.testTag("sheet_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 2. Fixed-height scrollable body pane (smoothly scrolls when content overflows)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 16.dp),
            ) {
            if (pairingConfirmation != null) {
                PairingRequestSheetContent(
                    confirmation = pairingConfirmation,
                    onRespond = onRespondPairing,
                )
                if (phase !is TransferPhase.Idle) {
                    Spacer(Modifier.height(16.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Spacer(Modifier.height(16.dp))
                }
            }
            AnimatedContent(
                targetState = phase,
                contentKey = { state ->
                    when (state) {
                        TransferPhase.Idle -> "idle"
                        TransferPhase.ChoosingRoute -> "route"
                        is TransferPhase.SelectingDevice -> "select"
                        TransferPhase.BrowserQrSharing -> "qr"
                        is TransferPhase.WaitingAcceptance -> if (state.isIncoming) "wait_in" else "wait_out"
                        is TransferPhase.Transferring -> "xfer"
                        is TransferPhase.Finished -> "done_${state.outcome.name}"
                    }
                },
                transitionSpec = {
                    (fadeIn(tween(240)) +
                        slideInVertically(tween(260)) { it / 10 } +
                        scaleIn(tween(260), initialScale = 0.97f)) togetherWith
                        fadeOut(tween(150))
                },
                label = "transfer_sheet_phase",
            ) { activePhase ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    when (activePhase) {
                        TransferPhase.Idle -> Unit

                        TransferPhase.ChoosingRoute -> {
                            if (shareItems.isNotEmpty()) {
                                SelectedPayloadCard(
                                    shareItems = shareItems,
                                    onShareViaAndroid = onShareViaAndroid,
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            RouteChoiceCard(
                                title = stringResource(R.string.sheet_route_nearby),
                                subtitle = stringResource(R.string.sheet_route_nearby_desc),
                                icon = {
                                    Icon(Icons.Outlined.Wifi, contentDescription = null, modifier = Modifier.size(28.dp))
                                },
                                onClick = { onSelectRoute(TransferRoute.NEARBY) },
                                testTag = "route_nearby_card",
                            )
                            Spacer(Modifier.height(10.dp))
                            RouteChoiceCard(
                                title = stringResource(R.string.sheet_route_p2p),
                                subtitle = stringResource(R.string.sheet_route_p2p_desc),
                                icon = {
                                    Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(28.dp))
                                },
                                onClick = { onSelectRoute(TransferRoute.P2P) },
                                testTag = "route_p2p_card",
                            )
                        }

                        is TransferPhase.SelectingDevice -> {
                            // Live animated scan progress shimmer when discovering peers
                            AnimatedVisibility(
                                visible = activePhase.isScanning,
                                enter = expandVertically(tween(200)) + fadeIn(tween(180)),
                                exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
                            ) {
                                val scanProgress = (
                                    activePhase.secondsRemaining.toFloat() /
                                        TransferStateMachine.NEARBY_SCAN_SECONDS.coerceAtLeast(1).toFloat()
                                    ).coerceIn(0f, 1f)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    DroprAnimatedProgressBar(
                                        progress = scanProgress,
                                        isActive = true,
                                        accentColor = StatusConnected,
                                        barHeight = 4.dp,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }

                            if (shareItems.isNotEmpty()) {
                                SelectedPayloadCard(
                                    shareItems = shareItems,
                                    onShareViaAndroid = onShareViaAndroid,
                                )
                                Spacer(Modifier.height(12.dp))
                            }

                            val pairedDiscovered = remember(pairedDevices, discoveredDevices) {
                                val pairedMap = pairedDevices.associateBy { it.droprId }
                                discoveredDevices.filter { it.droprId in pairedMap }
                            }
                            val pairedAutoIds = remember(pairedDevices) {
                                pairedDevices.filter { it.autoAccept }.map { it.droprId }.toSet()
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FilterChip(
                                    selected = !filterPairedOnly,
                                    onClick = { filterPairedOnly = false },
                                    label = {
                                        Text("${stringResource(R.string.sheet_filter_all)} (${discoveredDevices.size})")
                                    },
                                    modifier = Modifier.testTag("sheet_filter_all_chip"),
                                )
                                FilterChip(
                                    selected = filterPairedOnly,
                                    onClick = { filterPairedOnly = true },
                                    label = {
                                        Text("${stringResource(R.string.sheet_filter_paired)} (${pairedDiscovered.size})")
                                    },
                                    modifier = Modifier.testTag("sheet_filter_paired_chip"),
                                )
                            }

                            Spacer(Modifier.height(10.dp))

                            val items = if (filterPairedOnly) pairedDiscovered else discoveredDevices

                            AnimatedContent(
                                targetState = items.isEmpty(),
                                transitionSpec = {
                                    fadeIn(tween(220)) togetherWith fadeOut(tween(140))
                                },
                                label = "sheet_device_list_swap",
                            ) { isEmpty ->
                                if (isEmpty) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 18.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        if (activePhase.isScanning) {
                                            SearchingLoadingAnimation(
                                                diameter = 112.dp,
                                                showDots = true,
                                            )
                                        } else {
                                            DroprBrandMark(
                                                badgeSize = 56.dp,
                                                mode = DroprMarkMode.IDLE,
                                            )
                                        }
                                        Text(
                                            text = if (filterPairedOnly) {
                                                stringResource(R.string.sheet_no_paired_devices)
                                            } else {
                                                stringResource(R.string.sheet_no_devices_found)
                                            },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (pairedDiscovered.size >= 2) {
                                            FilledTonalButton(
                                                onClick = { onSendToAll(pairedDiscovered) },
                                                shape = CircleShape,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(48.dp)
                                                    .testTag("sheet_send_all_button"),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Wifi,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(stringResource(R.string.sheet_send_to_all, pairedDiscovered.size))
                                            }
                                        }
                                        items.forEach { dev ->
                                            DevicePickerRow(
                                                device = dev,
                                                hasAutoAccept = dev.droprId in pairedAutoIds,
                                                onClick = { onSelectDevice(dev) },
                                            )
                                        }
                                    }
                                }
                            }

                            // Inline expandable offline hotspot QR code card (no mobile data)
                            InlineHotspotQrCard(hotspotState = hotspotState)
                        }

                        TransferPhase.BrowserQrSharing -> {
                            InlineBrowserQrContent(
                                session = browserSession,
                                onBackToDevices = onBackFromQrToDevices,
                                onClose = onDismiss,
                            )
                        }

                        is TransferPhase.WaitingAcceptance -> {
                            val totalWait = TransferStateMachine.REQUEST_TIMEOUT_SECONDS.coerceAtLeast(1)
                            val countdownProgress = (activePhase.secondsRemaining.toFloat() / totalWait.toFloat())
                                .coerceIn(0f, 1f)

                            if (activePhase.isIncoming) {
                                val isKnown = pairedDevices.any { it.droprId == activePhase.senderId }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    DroprBrandMark(badgeSize = 52.dp, mode = DroprMarkMode.SCANNING)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = activePhase.peerName,
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Surface(
                                            shape = CircleShape,
                                            color = (if (isKnown) StatusConnected else StatusWaiting).copy(alpha = 0.14f),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Icon(
                                                    imageVector = if (isKnown) Icons.Outlined.Lock else Icons.Outlined.WarningAmber,
                                                    contentDescription = null,
                                                    tint = if (isKnown) StatusConnected else StatusWaiting,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                                Text(
                                                    text = if (isKnown) {
                                                        stringResource(R.string.brand_mtls_pill)
                                                    } else {
                                                        stringResource(R.string.sheet_unpaired_badge)
                                                    },
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = if (isKnown) StatusConnected else StatusWaiting,
                                                )
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = activePhase.peerName,
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        Text(
                                            text = activePhase.itemSummary,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        DroprAnimatedProgressBar(
                                            progress = countdownProgress,
                                            isActive = false,
                                            accentColor = StatusWaiting,
                                            barHeight = 5.dp,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Text(
                                            text = stringResource(R.string.sheet_seconds_left, activePhase.secondsRemaining),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = StatusWaiting,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(20.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = onDeclineIncoming,
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(vertical = 14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("incoming_decline_button"),
                                    ) {
                                        Text(stringResource(R.string.action_decline))
                                    }
                                    Button(
                                        onClick = { onAcceptIncoming(isKnown) },
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(vertical = 14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("incoming_accept_button"),
                                    ) {
                                        Text(stringResource(R.string.action_accept))
                                    }
                                }
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    DroprBrandMark(badgeSize = 52.dp, mode = DroprMarkMode.SCANNING)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(
                                                R.string.sheet_waiting_for,
                                                activePhase.peerName,
                                                activePhase.secondsRemaining,
                                            ),
                                            style = MaterialTheme.typography.titleLarge,
                                        )
                                        Text(
                                            text = activePhase.itemSummary,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                                DroprAnimatedProgressBar(
                                    progress = countdownProgress,
                                    isActive = true,
                                    accentColor = MaterialTheme.colorScheme.primary,
                                    barHeight = 6.dp,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(14.dp))
                                OutlinedButton(
                                    onClick = onCancelTransfer,
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(vertical = 12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("waiting_cancel_button"),
                                ) {
                                    Text(stringResource(R.string.action_cancel), color = StatusError)
                                }
                            }
                        }

                        is TransferPhase.Transferring -> {
                            FileTransferView(
                                phase = activePhase,
                                queueItems = shareItems,
                                onRequestCancel = { showCancelConfirm = true },
                            )
                        }

                        is TransferPhase.Finished -> {
                            val isPositive = activePhase.outcome == TransferOutcome.ACCEPTED ||
                                activePhase.outcome == TransferOutcome.COMPLETED
                            val completedUri = activePhase.savedUri?.takeIf { it.isNotBlank() }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AnimatedOutcomeBadge(isPositive = isPositive)
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = when (activePhase.outcome) {
                                            TransferOutcome.ACCEPTED ->
                                                stringResource(R.string.sheet_done_accepted, activePhase.peerName)
                                            TransferOutcome.COMPLETED ->
                                                stringResource(R.string.sheet_done_received, activePhase.savedLocationLabel ?: "Dropr")
                                            TransferOutcome.DECLINED -> stringResource(R.string.sheet_done_declined)
                                            TransferOutcome.EXPIRED -> stringResource(R.string.sheet_done_expired)
                                            TransferOutcome.CANCELLED -> stringResource(R.string.sheet_done_cancelled)
                                            TransferOutcome.INTEGRITY_FAILED -> stringResource(R.string.sheet_done_integrity)
                                            TransferOutcome.ERROR -> stringResource(R.string.sheet_done_error)
                                        },
                                        style = MaterialTheme.typography.titleLarge,
                                    )
                                    if (!activePhase.fileName.isNullOrBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = activePhase.fileName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(20.dp))
                            if (activePhase.outcome == TransferOutcome.COMPLETED && completedUri != null) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        OutlinedButton(
                                            onClick = { onShowFolder(activePhase.savedLocationLabel ?: "Downloads/Dropr") },
                                            shape = CircleShape,
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text(stringResource(R.string.action_show_in_folder))
                                        }
                                        Button(
                                            onClick = { onOpenReceived(completedUri, "*/*") },
                                            shape = CircleShape,
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text(stringResource(R.string.action_open))
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            onShareReceived(
                                                completedUri,
                                                "*/*",
                                                activePhase.fileName ?: "file",
                                            )
                                        },
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("finished_share_android_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Share,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.sheet_share_android))
                                    }
                                }
                            } else if (
                                activePhase.outcome == TransferOutcome.EXPIRED ||
                                activePhase.outcome == TransferOutcome.ERROR ||
                                (activePhase.outcome == TransferOutcome.CANCELLED && shareItems.isNotEmpty())
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = onDismiss,
                                        shape = CircleShape,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(stringResource(R.string.action_close))
                                    }
                                    Button(
                                        onClick = onRetry,
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("transfer_retry_button"),
                                    ) {
                                        Text(stringResource(R.string.action_retry))
                                    }
                                }
                            } else {
                                Button(
                                    onClick = onDismiss,
                                    shape = CircleShape,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.action_close))
                                }
                            }
                        }
                    }
                }
            }
            }

            // 3. Pinned bottom action dock so QR scan, Offline Hotspot, and QR Web are always one tap away
            AnimatedVisibility(
                visible = pairingConfirmation == null && phase is TransferPhase.SelectingDevice,
                enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
                exit = fadeOut(tween(120)),
            ) {
                SheetActionDock(
                    isWifiConnected = isWifiConnected,
                    hotspotState = hotspotState,
                    onOpenQrScanner = onOpenQrScanner,
                    onStartHotspot = onStartHotspot,
                    onStopHotspot = onStopHotspot,
                    onOpenBrowserQrShare = onOpenBrowserQrShare,
                )
            }
            }
        }
    }

    if (showCancelConfirm) {
        com.example.ui.components.DroprModalSheet(
            title = stringResource(R.string.dialog_cancel_transfer_title),
            icon = Icons.Outlined.Close,
            accentColor = StatusError,
            onDismiss = { showCancelConfirm = false },
        ) {
            Text(
                text = stringResource(R.string.dialog_cancel_transfer_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { showCancelConfirm = false },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.action_continue))
                }
                Button(
                    onClick = {
                        showCancelConfirm = false
                        onCancelTransfer()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StatusError,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("confirm_cancel_transfer_button"),
                ) {
                    Text(stringResource(R.string.action_cancel_transfer))
                }
            }
        }
    }
}

@Composable
private fun SelectedPayloadCard(
    shareItems: List<ShareItem>,
    onShareViaAndroid: () -> Unit,
) {
    val totalBytes = remember(shareItems) { shareItems.sumOf { it.sizeBytes.coerceAtLeast(0L) } }
    val title = if (shareItems.size == 1) {
        shareItems.first().displayName
    } else {
        stringResource(R.string.sheet_files_count, shareItems.size)
    }
    val subtitle = if (totalBytes > 0L) {
        "${stringResource(R.string.sheet_selected_ready)} · ${formatByteSize(totalBytes)}"
    } else {
        stringResource(R.string.sheet_selected_ready)
    }
    val icon = if (shareItems.size == 1 && shareItems.first().isText) {
        Icons.Outlined.Description
    } else {
        Icons.Outlined.InsertDriveFile
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("selected_payload_card"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (totalBytes > 0L) {
                    Text(
                        text = formatByteSize(totalBytes),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = onShareViaAndroid,
                modifier = Modifier.testTag("sheet_android_share_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Share,
                    contentDescription = stringResource(R.string.sheet_share_android),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun InlineBrowserQrContent(
    session: BrowserShareSession,
    onBackToDevices: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBackToDevices,
                modifier = Modifier.testTag("qr_back_to_devices_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.sheet_qr_back_to_devices),
                )
            }
            Text(
                text = stringResource(R.string.sheet_qr_back_to_devices),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
                modifier = Modifier.padding(12.dp),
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
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.sheet_qr_open_browser_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${session.displayTitle} · ${formatByteSize(session.totalBytes)}",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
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
                        onClick = onClose,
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
                Button(onClick = onClose, shape = CircleShape, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.action_close))
                }
            }
            BrowserServerStatus.ERROR_TOO_LARGE -> {
                Text(
                    text = stringResource(R.string.qr_error_too_large),
                    style = MaterialTheme.typography.bodyLarge,
                    color = StatusError,
                    textAlign = TextAlign.Center,
                )
            }
            BrowserServerStatus.ERROR_NO_WIFI -> {
                Text(
                    text = stringResource(R.string.qr_error_no_wifi),
                    style = MaterialTheme.typography.bodyLarge,
                    color = StatusError,
                    textAlign = TextAlign.Center,
                )
            }
            BrowserServerStatus.EXPIRED -> {
                Text(
                    text = stringResource(R.string.qr_status_expired),
                    style = MaterialTheme.typography.titleMedium,
                    color = StatusWaiting,
                )
            }
            else -> Unit
        }
    }
}

@Composable
private fun RouteChoiceCard(
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon()
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DevicePickerRow(
    device: DiscoveredDevice,
    hasAutoAccept: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "device_row_scale",
    )

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = 1.dp,
            color = if (device.isPaired) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(22.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(bounded = true),
                onClick = onClick,
            )
            .testTag("picker_device_${device.droprId}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                DeviceShapeIcon(kind = device.deviceKind, contentDescription = null)
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .align(Alignment.BottomEnd)
                        .background(MaterialTheme.colorScheme.surfaceContainer, CircleShape)
                        .padding(2.dp)
                        .background(StatusConnected, CircleShape),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (hasAutoAccept) {
                        Surface(
                            shape = CircleShape,
                            color = StatusConnected.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = stringResource(R.string.sheet_auto_badge),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = StatusConnected,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                StatusDotLabel(
                    isOnline = true,
                    label = if (device.isPaired) {
                        stringResource(R.string.status_paired)
                    } else {
                        stringResource(R.string.status_nearby)
                    },
                )
            }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Send,
                    contentDescription = stringResource(R.string.action_send),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun PairingRequestSheetContent(
    confirmation: PendingPairingConfirmation,
    onRespond: (Boolean) -> Unit,
) {
    val parts = remember(confirmation.sixDigitCode) {
        confirmation.sixDigitCode.chunked(3)
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DroprBrandMark(badgeSize = 52.dp, mode = DroprMarkMode.SCANNING)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = confirmation.peerName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = stringResource(
                                if (confirmation.isIncoming) {
                                    R.string.sheet_pair_incoming_badge
                                } else {
                                    R.string.sheet_pair_outgoing_badge
                                }
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.testTag("pairing_sheet_code"),
                ) {
                    parts.forEach { group ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = group,
                                fontSize = 32.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                letterSpacing = 4.sp,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
                Text(
                    text = confirmation.peerId,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = { onRespond(false) },
                shape = CircleShape,
                contentPadding = PaddingValues(vertical = 14.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("pairing_decline_button"),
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
                contentPadding = PaddingValues(vertical = 14.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("pairing_accept_button"),
            ) {
                Text(stringResource(R.string.sheet_pair_accept), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * Inline expandable QR card for LocalOnlyHotspot (strictly offline, no mobile data) shown
 * inside the scrollable middle area of the fixed-height share sheet.
 */
@Composable
private fun InlineHotspotQrCard(
    hotspotState: HotspotState,
) {
    AnimatedVisibility(
        visible = (hotspotState.isActive && hotspotState.ticket != null) || hotspotState.errorReasonCode != null,
        enter = expandVertically(tween(220)) + fadeIn(tween(200)),
        exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val ticket = hotspotState.ticket
            if (hotspotState.isActive && ticket != null) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, StatusConnected.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = StatusConnected.copy(alpha = 0.14f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                RadarPulseDot()
                                Text(
                                    text = stringResource(R.string.sheet_offline_hotspot_no_data_badge),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = StatusConnected,
                                )
                            }
                        }

                        QrCodeImage(
                            payload = ticket.toUriString(),
                            contentDescription = stringResource(R.string.sheet_offline_hotspot_cta),
                        )

                        Text(
                            text = stringResource(R.string.pair_hotspot_active, hotspotState.secondsRemaining),
                            style = MaterialTheme.typography.labelMedium,
                            color = StatusConnected,
                        )
                    }
                }
            }
            if (hotspotState.errorReasonCode != null) {
                Text(
                    text = stringResource(R.string.pair_hotspot_error),
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusError,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * Fixed bottom action dock with tactile spring feedback for instant QR scan,
 * offline LocalOnlyHotspot (no mobile data), and browser QR web share.
 */
@Composable
private fun SheetActionDock(
    isWifiConnected: Boolean,
    hotspotState: HotspotState,
    onOpenQrScanner: () -> Unit,
    onStartHotspot: () -> Unit,
    onStopHotspot: () -> Unit,
    onOpenBrowserQrShare: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SheetDockButton(
                label = stringResource(R.string.sheet_dock_scan),
                icon = {
                    Icon(
                        imageVector = Icons.Outlined.QrCodeScanner,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                onClick = onOpenQrScanner,
                testTag = "sheet_scan_qr_button",
                modifier = Modifier.weight(1f),
            )

            val hotspotActive = hotspotState.isActive
            val hotspotBg = when {
                hotspotActive -> DroprEmerald.copy(alpha = 0.16f)
                !isWifiConnected -> DroprAmber.copy(alpha = 0.16f)
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            }
            val hotspotFg = when {
                hotspotActive -> DroprEmerald
                !isWifiConnected -> DroprAmber
                else -> MaterialTheme.colorScheme.onSurface
            }
            SheetDockButton(
                label = stringResource(if (hotspotActive) R.string.sheet_dock_stop else R.string.sheet_dock_hotspot),
                icon = {
                    if (hotspotState.isStarting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = hotspotFg,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.WifiTethering,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
                containerColor = hotspotBg,
                contentColor = hotspotFg,
                enabled = !hotspotState.isStarting,
                onClick = if (hotspotActive) onStopHotspot else onStartHotspot,
                testTag = if (hotspotActive) "sheet_stop_hotspot_button" else "sheet_start_hotspot_button",
                modifier = Modifier.weight(1f),
            )

            SheetDockButton(
                label = stringResource(R.string.sheet_dock_qr_web),
                icon = {
                    Icon(
                        imageVector = Icons.Outlined.QrCode2,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                onClick = onOpenBrowserQrShare,
                testTag = "sheet_no_app_qr_button",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SheetDockButton(
    label: String,
    icon: @Composable () -> Unit,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.95f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "sheet_dock_scale",
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier
            .height(58.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(18.dp))
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(bounded = true),
                onClick = onClick,
            )
            .testTag(testTag),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            icon()
            Spacer(Modifier.height(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}


