package com.example.ui.screens.labs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DevicesOther
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.labs.ApkExtractor
import com.example.core.labs.DroprRoomCode
import com.example.core.labs.InstalledAppEntry
import com.example.core.transfer.DiscoveredDevice
import com.example.core.transfer.LocalIpResolver
import com.example.core.transfer.formatByteSize
import com.example.ui.components.QrCodeImage
import com.example.ui.components.RadarPulseDot
import com.example.ui.theme.DroprEmerald
import com.example.ui.theme.StatusConnected
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun RoomToolView(
    activeRoomCode: String?,
    discoveredDevices: List<DiscoveredDevice>,
    onSetRoomCode: (String?) -> Unit,
    onOpenRoomSend: () -> Unit,
    onRescanPeers: () -> Unit,
) {
    val context = LocalContext.current
    var joinInput by remember { mutableStateOf("") }
    var joinError by remember { mutableStateOf(false) }

    val copyText: (String, Int) -> Unit = { value, toastRes ->
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (cm != null && runCatching { cm.setPrimaryClip(ClipData.newPlainText("Dropr Room", value)) }.isSuccess) {
            Toast.makeText(context, toastRes, Toast.LENGTH_SHORT).show()
        }
    }

    val roomPeers = remember(discoveredDevices, activeRoomCode) {
        if (activeRoomCode.isNullOrBlank()) emptyList()
        else discoveredDevices.filter { it.roomCode == activeRoomCode }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!activeRoomCode.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RadarPulseDot()
                        Text(
                            text = stringResource(R.string.labs_room_active),
                            style = MaterialTheme.typography.labelLarge,
                            color = DroprEmerald,
                        )
                    }
                    Text(
                        text = activeRoomCode,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    Text(
                        text = stringResource(R.string.labs_room_peers_in_room, roomPeers.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalIconButton(onClick = { copyText(activeRoomCode, R.string.labs_room_copied) }) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(R.string.labs_copy_code))
                        }
                        FilledTonalIconButton(
                            onClick = {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, activeRoomCode)
                                }
                                runCatching { context.startActivity(Intent.createChooser(send, activeRoomCode)) }
                            },
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.labs_room_share_code))
                        }
                        FilledTonalIconButton(onClick = onRescanPeers) {
                            Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.labs_room_rescan))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onSetRoomCode(null) },
                            shape = CircleShape,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.labs_room_leave))
                        }
                        Button(
                            onClick = onOpenRoomSend,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.action_send))
                        }
                    }
                }
            }
        } else {
            Button(
                onClick = { onSetRoomCode(DroprRoomCode.generate()) },
                shape = CircleShape,
                contentPadding = PaddingValues(vertical = 13.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("labs_create_room_button"),
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.labs_room_create))
            }

            OutlinedTextField(
                value = joinInput,
                onValueChange = {
                    joinInput = it.uppercase().take(7)
                    joinError = false
                },
                label = { Text(stringResource(R.string.labs_room_join_label)) },
                isError = joinError,
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                trailingIcon = {
                    IconButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clip = cm?.primaryClip?.takeIf { it.itemCount > 0 }
                                ?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                            if (clip.isNotEmpty()) {
                                joinInput = clip.uppercase().take(7)
                                joinError = false
                            }
                        },
                    ) {
                        Icon(Icons.Outlined.ContentPaste, contentDescription = stringResource(R.string.labs_room_paste))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            FilledTonalButton(
                onClick = {
                    val normalized = DroprRoomCode.normalize(joinInput)
                    if (normalized == null) {
                        joinError = true
                    } else {
                        onSetRoomCode(normalized)
                        joinInput = ""
                    }
                },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.AutoMirrored.Outlined.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.labs_room_join))
            }
        }
    }
}

@Composable
fun ApkExtractorToolView(
    onShareApk: (InstalledAppEntry) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf<List<InstalledAppEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var sortBySize by remember { mutableStateOf(false) }

    val refresh: () -> Unit = {
        scope.launch {
            loading = true
            apps = withContext(Dispatchers.IO) { ApkExtractor.listUserApps(context.applicationContext) }
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    val filtered = remember(apps, query, sortBySize) {
        val q = query.trim().lowercase()
        val base = if (q.isEmpty()) apps else apps.filter {
            it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
        if (sortBySize) base.sortedByDescending { it.sizeBytes } else base.sortedBy { it.label.lowercase() }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                placeholder = { Text(stringResource(R.string.picker_search_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f),
            )
            FilledTonalIconButton(onClick = refresh, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.labs_apk_refresh))
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !sortBySize,
                onClick = { sortBySize = false },
                label = { Text(stringResource(R.string.labs_apk_sort_name)) },
            )
            FilterChip(
                selected = sortBySize,
                onClick = { sortBySize = true },
                label = { Text(stringResource(R.string.labs_apk_sort_size)) },
            )
        }

        if (loading) {
            Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp))
            }
        } else {
            filtered.take(25).forEach { entry ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = entry.label.take(1).uppercase(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "v${entry.versionName} · ${formatByteSize(entry.sizeBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { onShareApk(entry) }) {
                            Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = stringResource(R.string.action_send))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OfflineQrToolView(
    onSendTextNote: (String) -> Unit,
) {
    val context = LocalContext.current
    var draft by remember { mutableStateOf("") }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        OutlinedTextField(
            value = draft,
            onValueChange = { if (it.length <= 500) draft = it },
            placeholder = { Text(stringResource(R.string.labs_qr_hint)) },
            minLines = 2,
            maxLines = 4,
            shape = RoundedCornerShape(16.dp),
            trailingIcon = {
                IconButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val clip = cm?.primaryClip?.takeIf { it.itemCount > 0 }
                            ?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                        if (clip.isNotEmpty()) draft = clip.take(500)
                    },
                ) {
                    Icon(Icons.Outlined.ContentPaste, contentDescription = stringResource(R.string.labs_qr_paste))
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (draft.isNotBlank()) {
            QrCodeImage(
                payload = draft.trim(),
                contentDescription = stringResource(R.string.labs_qr_title),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        if (cm != null && runCatching {
                                cm.setPrimaryClip(ClipData.newPlainText("Dropr QR", draft.trim()))
                            }.isSuccess
                        ) {
                            Toast.makeText(context, R.string.labs_qr_copied, Toast.LENGTH_SHORT).show()
                        }
                    },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.labs_qr_copy))
                }
                Button(
                    onClick = { onSendTextNote(draft.trim()) },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.action_send))
                }
            }
        }
    }
}

@Composable
fun DiagnosticsToolView(
    droprId: String,
    fullFingerprintHex: String,
    isWifiConnected: Boolean,
    isAwake: Boolean,
    listeningPort: Int?,
    peerCount: Int,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var localIp by remember { mutableStateOf<String?>(null) }

    val refresh: () -> Unit = {
        scope.launch {
            localIp = withContext(Dispatchers.IO) { LocalIpResolver.findLocalWifiIpv4() }
        }
    }
    LaunchedEffect(Unit) { refresh() }

    val unavailable = stringResource(R.string.labs_diag_unavailable)
    val ipDisplay = localIp ?: unavailable
    val portDisplay = listeningPort?.toString() ?: unavailable
    val statusDisplay = when {
        !isAwake -> stringResource(R.string.tile_state_sleeping)
        isWifiConnected -> stringResource(R.string.devices_status_online)
        else -> stringResource(R.string.devices_status_offline)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DiagRow(stringResource(R.string.labs_diag_status), statusDisplay, highlight = isAwake && isWifiConnected)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                DiagRow(stringResource(R.string.labs_diag_ip), ipDisplay)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                DiagRow(stringResource(R.string.labs_diag_port), portDisplay)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                DiagRow(stringResource(R.string.labs_diag_peers), peerCount.toString())
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                DiagRow("Dropr ID", droprId)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                Text(
                    text = stringResource(R.string.labs_diag_fingerprint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = fullFingerprintHex.chunked(8).joinToString(" "),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = refresh, shape = CircleShape, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.picker_refresh))
            }
            Button(
                onClick = {
                    val report = "Dropr ID: $droprId\nStatus: $statusDisplay\nIP: $ipDisplay\nPort: $portDisplay\nPeers: $peerCount\nSHA-256: $fullFingerprintHex"
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    if (cm != null && runCatching { cm.setPrimaryClip(ClipData.newPlainText("Dropr Diagnostics", report)) }.isSuccess) {
                        Toast.makeText(context, R.string.labs_diag_copied, Toast.LENGTH_SHORT).show()
                    }
                },
                shape = CircleShape,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Outlined.DevicesOther, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.labs_diag_copy_all), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun DiagRow(
    label: String,
    value: String,
    highlight: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = if (highlight) FontFamily.Default else FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
            ),
            color = if (highlight) StatusConnected else MaterialTheme.colorScheme.onSurface,
        )
    }
}
