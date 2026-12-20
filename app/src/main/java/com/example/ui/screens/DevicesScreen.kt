package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.storage.DeviceKind
import com.example.core.storage.PairedDeviceEntity
import com.example.core.transfer.DiscoveredDevice
import com.example.ui.components.DeviceShapeIcon
import com.example.ui.components.DroprBrandMark
import com.example.ui.components.DroprMarkMode
import com.example.ui.components.DroprModalSheet
import com.example.ui.components.RadarPulseDot
import com.example.ui.components.StatusDotLabel
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusWaiting
import java.text.DateFormat
import java.util.Date

@Composable
fun DevicesScreen(
    droprId: String,
    pairedDevices: List<PairedDeviceEntity>,
    discoveredDevices: List<DiscoveredDevice>,
    onlineDeviceIds: Set<String>,
    isWifiConnected: Boolean,
    isAwake: Boolean = true,
    missingNearbyPermission: Boolean,
    missingNotifPermission: Boolean,
    missingFsiPermission: Boolean,
    deviceKindOf: (PairedDeviceEntity) -> DeviceKind,
    onRequestPermissions: () -> Unit,
    onOpenFsiSettings: () -> Unit,
    onTogglePower: () -> Unit = {},
    onOpenQrScanner: () -> Unit = {},
    onAddDevice: () -> Unit,
    onOpenBrowserQr: () -> Unit,
    onStartSend: () -> Unit,
    onStartTextNote: () -> Unit = {},
    onSendToDevice: (String) -> Unit,
    onPairNearby: (DiscoveredDevice) -> Unit,
    onToggleAutoAccept: (String, Boolean) -> Unit,
    onUpdateDevice: (String, String, DeviceKind, Boolean) -> Unit,
    onForgetDevice: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val copiedIdMsg = stringResource(R.string.devices_id_copied)
    var deviceToForget by remember { mutableStateOf<PairedDeviceEntity?>(null) }
    var deviceToEdit by remember { mutableStateOf<PairedDeviceEntity?>(null) }
    val unpairedNearby = remember(discoveredDevices, pairedDevices) {
        val pairedIds = pairedDevices.map { it.droprId }.toSet()
        discoveredDevices.filter { it.droprId !in pairedIds }
    }
    val glowColor = if (isWifiConnected) MaterialTheme.colorScheme.primary else StatusWaiting

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glowColor.copy(alpha = 0.11f), Color.Transparent),
                        center = Offset(size.width * 0.85f, 0f),
                        radius = size.width * 0.85f,
                    ),
                    radius = size.width * 0.85f,
                    center = Offset(size.width * 0.85f, 0f),
                )
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(14.dp))

            // Brand hero header with tappable ID copy chip and live Wi-Fi status pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    DroprBrandMark(
                        badgeSize = 42.dp,
                        mode = if (isWifiConnected) DroprMarkMode.BREATHE else DroprMarkMode.IDLE,
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .clickable {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    if (cm != null && runCatching {
                                            cm.setPrimaryClip(ClipData.newPlainText("Dropr ID", droprId))
                                        }.isSuccess
                                    ) {
                                        Toast.makeText(context, copiedIdMsg, Toast.LENGTH_SHORT).show()
                                    }
                                }
                                .padding(end = 6.dp, top = 2.dp, bottom = 2.dp)
                                .testTag("copy_dropr_id_chip"),
                        ) {
                            Text(
                                text = droprId.take(11),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = stringResource(R.string.devices_id_copied),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }

                // Live Wake/Sleep + network status pill (tappable to sleep or wake Dropr)
                val pillColor = when {
                    !isAwake -> MaterialTheme.colorScheme.outline
                    isWifiConnected -> StatusConnected
                    else -> StatusWaiting
                }
                val pillLabelRes = when {
                    !isAwake -> R.string.tile_state_sleeping
                    isWifiConnected -> R.string.devices_status_online
                    else -> R.string.devices_status_offline
                }
                Surface(
                    shape = CircleShape,
                    color = pillColor.copy(alpha = 0.14f),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .clickable(onClick = onTogglePower)
                        .testTag("toggle_dropr_power_pill"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        when {
                            !isAwake -> Icon(
                                imageVector = Icons.Outlined.PowerSettingsNew,
                                contentDescription = stringResource(R.string.widget_action_wake),
                                tint = pillColor,
                                modifier = Modifier.size(14.dp),
                            )
                            isWifiConnected -> RadarPulseDot()
                            else -> Icon(
                                imageVector = Icons.Outlined.WifiOff,
                                contentDescription = null,
                                tint = pillColor,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                        Text(
                            text = stringResource(pillLabelRes),
                            style = MaterialTheme.typography.labelMedium,
                            color = pillColor,
                            maxLines = 1,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Primary 3-tile quick action bar: instant file pick, text note, browser QR
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickActionTile(
                    icon = Icons.Outlined.UploadFile,
                    label = stringResource(R.string.devices_quick_send),
                    isPrimary = true,
                    onClick = onStartSend,
                    testTag = "in_app_send_button",
                    modifier = Modifier.weight(1.25f),
                )
                QuickActionTile(
                    icon = Icons.Outlined.Description,
                    label = stringResource(R.string.devices_quick_note),
                    isPrimary = false,
                    onClick = onStartTextNote,
                    testTag = "quick_note_button",
                    modifier = Modifier.weight(1f),
                )
                QuickActionTile(
                    icon = Icons.Outlined.QrCode2,
                    label = stringResource(R.string.devices_quick_qr),
                    isPrimary = false,
                    onClick = onOpenBrowserQr,
                    testTag = "browser_qr_button",
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(12.dp))

            when {
                missingNearbyPermission -> {
                    StatusActionBanner(
                        text = stringResource(R.string.banner_missing_nearby),
                        actionLabel = stringResource(R.string.banner_grant),
                        onAction = onRequestPermissions,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                !isWifiConnected -> {
                    StatusActionBanner(
                        text = stringResource(R.string.banner_no_wifi),
                        actionLabel = null,
                        onAction = null,
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.WifiOff,
                                contentDescription = null,
                                tint = StatusWaiting,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                }
                missingNotifPermission -> {
                    StatusActionBanner(
                        text = stringResource(R.string.banner_missing_notif),
                        actionLabel = stringResource(R.string.banner_grant),
                        onAction = onRequestPermissions,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                missingFsiPermission -> {
                    StatusActionBanner(
                        text = stringResource(R.string.banner_missing_fsi),
                        actionLabel = stringResource(R.string.device_settings_action),
                        onAction = onOpenFsiSettings,
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }

            if (pairedDevices.isEmpty() && unpairedNearby.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val markMode = when {
                        !isAwake || !isWifiConnected -> DroprMarkMode.IDLE
                        else -> DroprMarkMode.BEACON
                    }
                    Surface(
                        shape = CircleShape,
                        color = when {
                            !isAwake -> MaterialTheme.colorScheme.surfaceContainerHigh
                            !isWifiConnected -> StatusWaiting.copy(alpha = 0.12f)
                            else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                        },
                        modifier = Modifier.size(104.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            DroprBrandMark(badgeSize = 72.dp, mode = markMode)
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    val emptyTitleRes = when {
                        !isAwake -> R.string.devices_sleep_title
                        !isWifiConnected -> R.string.devices_offline_title
                        else -> R.string.devices_empty_title
                    }
                    val emptyBodyRes = when {
                        !isAwake -> R.string.devices_sleep_body
                        !isWifiConnected -> R.string.devices_offline_body
                        else -> R.string.devices_empty_body
                    }

                    Text(
                        text = stringResource(emptyTitleRes),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(emptyBodyRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 360.dp),
                    )

                    Spacer(Modifier.height(16.dp))

                    // Helpful step-by-step guidance card when offline or waiting for peers
                    if (isAwake) {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 420.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                EmptyChecklistRow(
                                    stepNumber = "1",
                                    text = stringResource(
                                        if (isWifiConnected) R.string.devices_tip_wifi_1 else R.string.devices_tip_offline_1
                                    ),
                                )
                                EmptyChecklistRow(
                                    stepNumber = "2",
                                    text = stringResource(
                                        if (isWifiConnected) R.string.devices_tip_wifi_2 else R.string.devices_tip_offline_2
                                    ),
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BrandPromisePill(
                            icon = Icons.Outlined.Wifi,
                            label = stringResource(R.string.brand_offline_pill),
                        )
                        BrandPromisePill(
                            icon = Icons.Outlined.Lock,
                            label = stringResource(R.string.brand_mtls_pill),
                        )
                        BrandPromisePill(
                            icon = Icons.Outlined.PersonOff,
                            label = stringResource(R.string.brand_no_account_pill),
                        )
                    }

                    Spacer(Modifier.height(22.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 420.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onOpenQrScanner,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("empty_scan_qr_button"),
                        ) {
                            Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.qr_scanner_title),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Button(
                            onClick = onAddDevice,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("empty_generate_qr_button"),
                        ) {
                            Icon(Icons.Outlined.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.devices_generate_qr),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 28.dp),
                ) {
                    if (pairedDevices.isNotEmpty()) {
                        val onlinePairedCount = pairedDevices.count { it.droprId in onlineDeviceIds }
                        item(key = "paired_header") {
                            SectionCountHeader(
                                title = stringResource(R.string.devices_section_paired),
                                count = pairedDevices.size,
                                showPulse = onlinePairedCount > 0 && isWifiConnected,
                            )
                        }
                        items(pairedDevices, key = { it.droprId }) { device ->
                            val isOnline = device.droprId in onlineDeviceIds
                            PairedDeviceCard(
                                device = device,
                                kind = deviceKindOf(device),
                                isOnline = isOnline,
                                onSendClick = { onSendToDevice(device.droprId) },
                                onToggleAutoAccept = { enabled -> onToggleAutoAccept(device.droprId, enabled) },
                                onEditClick = { deviceToEdit = device },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                    if (unpairedNearby.isNotEmpty()) {
                        item(key = "nearby_header") {
                            Spacer(Modifier.height(6.dp))
                            SectionCountHeader(
                                title = stringResource(R.string.devices_nearby_header),
                                count = unpairedNearby.size,
                                showPulse = isWifiConnected,
                            )
                        }
                        items(unpairedNearby, key = { "nearby_${it.droprId}" }) { dev ->
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem()
                                    .testTag("nearby_device_card_${dev.droprId}"),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box {
                                        DeviceShapeIcon(kind = dev.deviceKind, contentDescription = null)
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
                                        Text(
                                            text = dev.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        StatusDotLabel(
                                            isOnline = true,
                                            label = stringResource(R.string.status_nearby),
                                        )
                                    }
                                    Button(
                                        onClick = { onPairNearby(dev) },
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                        modifier = Modifier.testTag("pair_nearby_button_${dev.droprId}"),
                                    ) {
                                        Text(stringResource(R.string.action_pair))
                                    }
                                }
                            }
                        }
                    }
                    item(key = "add_device_footer") {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = onOpenQrScanner,
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("footer_scan_qr_button"),
                            ) {
                                Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.qr_scanner_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Button(
                                onClick = onAddDevice,
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("add_device_button"),
                            ) {
                                Icon(Icons.Outlined.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.devices_generate_qr),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    deviceToEdit?.let { target ->
        RememberedDeviceSettingsDialog(
            device = target,
            initialKind = deviceKindOf(target),
            onSave = { name, kind, autoAccept ->
                onUpdateDevice(target.droprId, name, kind, autoAccept)
                deviceToEdit = null
            },
            onForget = {
                deviceToEdit = null
                deviceToForget = target
            },
            onDismiss = { deviceToEdit = null },
        )
    }

    deviceToForget?.let { target ->
        DroprModalSheet(
            title = stringResource(R.string.dialog_forget_title),
            icon = Icons.Outlined.DeleteOutline,
            accentColor = MaterialTheme.colorScheme.error,
            onDismiss = { deviceToForget = null },
        ) {
            Text(
                text = stringResource(R.string.dialog_forget_body, target.name),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { deviceToForget = null },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.action_cancel), maxLines = 1)
                }
                Button(
                    onClick = {
                        onForgetDevice(target.droprId)
                        deviceToForget = null
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("confirm_forget_button"),
                ) {
                    Text(stringResource(R.string.action_forget), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    isPrimary: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    val bg = if (isPrimary) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val fg = if (isPrimary) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = bg,
        modifier = modifier
            .height(64.dp)
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SectionCountHeader(
    title: String,
    count: Int,
    showPulse: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showPulse) {
            RadarPulseDot()
        }
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
            )
        }
    }
}

@Composable
private fun PairedDeviceCard(
    device: PairedDeviceEntity,
    kind: DeviceKind,
    isOnline: Boolean,
    onSendClick: () -> Unit,
    onToggleAutoAccept: (Boolean) -> Unit,
    onEditClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val kindLabel = when (kind) {
        DeviceKind.PHONE -> stringResource(R.string.device_kind_phone)
        DeviceKind.TABLET -> stringResource(R.string.device_kind_tablet)
        DeviceKind.DESKTOP -> stringResource(R.string.device_kind_desktop)
    }
    val statusText = if (isOnline) {
        stringResource(R.string.status_connected)
    } else {
        stringResource(R.string.status_unavailable)
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .testTag("paired_device_card_${device.droprId}"),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box {
                    DeviceShapeIcon(kind = kind, contentDescription = kindLabel)
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .align(Alignment.BottomEnd)
                            .background(MaterialTheme.colorScheme.surfaceContainer, CircleShape)
                            .padding(2.dp)
                            .background(
                                if (isOnline) StatusConnected else MaterialTheme.colorScheme.outline,
                                CircleShape,
                            ),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    StatusDotLabel(isOnline = isOnline, label = "$kindLabel · $statusText")
                }
                FilledTonalIconButton(
                    onClick = onSendClick,
                    modifier = Modifier.testTag("send_to_device_button_${device.droprId}"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Send,
                        contentDescription = stringResource(R.string.action_send),
                    )
                }
                IconButton(
                    onClick = onEditClick,
                    modifier = Modifier.testTag("device_settings_button_${device.droprId}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = stringResource(R.string.device_settings_action),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.label_auto_accept),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Switch(
                    checked = device.autoAccept,
                    onCheckedChange = onToggleAutoAccept,
                    modifier = Modifier.testTag("auto_accept_switch_${device.droprId}"),
                )
            }
        }
    }
}

@Composable
private fun RememberedDeviceSettingsDialog(
    device: PairedDeviceEntity,
    initialKind: DeviceKind,
    onSave: (String, DeviceKind, Boolean) -> Unit,
    onForget: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var name by remember(device.droprId) { mutableStateOf(device.name) }
    var selectedKind by remember(device.droprId) { mutableStateOf(initialKind) }
    var autoAccept by remember(device.droprId) { mutableStateOf(device.autoAccept) }
    val copiedMsg = stringResource(R.string.settings_fingerprint_copied)
    val lastSeenLabel = remember(device.lastSeenMs) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(device.lastSeenMs))
    }

    DroprModalSheet(
        title = stringResource(R.string.device_settings_title),
        subtitle = device.name,
        icon = Icons.Outlined.Tune,
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 32) name = it },
                label = { Text(stringResource(R.string.device_settings_name)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("device_settings_name_input"),
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.device_settings_type),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val kinds = listOf(
                    DeviceKind.PHONE to R.string.device_kind_phone,
                    DeviceKind.TABLET to R.string.device_kind_tablet,
                    DeviceKind.DESKTOP to R.string.device_kind_desktop,
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    kinds.forEachIndexed { idx, (kind, labelRes) ->
                        SegmentedButton(
                            selected = selectedKind == kind,
                            onClick = { selectedKind = kind },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = kinds.size),
                            modifier = Modifier.testTag("device_kind_${kind.name.lowercase()}"),
                        ) {
                            Text(stringResource(labelRes), maxLines = 1)
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.label_auto_accept),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Switch(
                        checked = autoAccept,
                        onCheckedChange = { autoAccept = it },
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.device_settings_id),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = device.droprId,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = stringResource(R.string.device_settings_last_seen, lastSeenLabel),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            if (cm != null && runCatching {
                                    cm.setPrimaryClip(
                                        ClipData.newPlainText("Dropr Peer Fingerprint", device.fingerprintSha256)
                                    )
                                }.isSuccess
                            ) {
                                Toast.makeText(context, copiedMsg, Toast.LENGTH_SHORT).show()
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.settings_copy_fingerprint),
                        )
                    }
                }
            }

            TextButton(
                onClick = onForget,
                modifier = Modifier
                    .align(Alignment.Start)
                    .testTag("forget_device_button_${device.droprId}"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_forget),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onDismiss,
                shape = CircleShape,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.action_cancel), maxLines = 1)
            }
            Button(
                onClick = { onSave(name.trim().ifBlank { device.name }, selectedKind, autoAccept) },
                enabled = name.isNotBlank(),
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .testTag("device_settings_save_button"),
            ) {
                Text(stringResource(R.string.action_save), maxLines = 1)
            }
        }
    }
}

@Composable
private fun StatusActionBanner(
    text: String,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    icon: (@Composable () -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                icon()
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
private fun BrandPromisePill(
    icon: ImageVector,
    label: String,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun EmptyChecklistRow(
    stepNumber: String,
    text: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stepNumber,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}
