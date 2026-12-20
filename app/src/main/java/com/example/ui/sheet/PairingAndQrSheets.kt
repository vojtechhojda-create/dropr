package com.example.ui.sheet

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.transfer.BrowserServerStatus
import com.example.core.transfer.BrowserShareSession
import com.example.core.transfer.HotspotState
import com.example.core.transfer.PendingPairingConfirmation
import com.example.core.transfer.formatByteSize
import com.example.ui.components.BrowserTransferProgressCard
import com.example.ui.components.QrCodeImage
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWaiting

/**
 * Pairing modal sheet supporting:
 * 1. Show pairing QR (Dropr ID, name, one-time token)
 * 2. Manual pairing entry (IP, port, token)
 * 3. Offline LocalOnlyHotspot QR handoff (with 90 s auto-shutdown warning)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairingModalSheet(
    droprId: String,
    ticketUri: String,
    hotspotState: HotspotState,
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

    val pairSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = pairSheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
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
                text = stringResource(R.string.pair_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.pair_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))

            val tabs = listOf(
                stringResource(R.string.pair_tab_qr),
                stringResource(R.string.pair_tab_manual),
                stringResource(R.string.pair_tab_hotspot),
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = tab == idx,
                        onClick = { tab = idx },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = tabs.size),
                    ) {
                        Text(label, maxLines = 1)
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            when (tab) {
                0 -> {
                    if (ticketUri.isNotBlank()) {
                        QrCodeImage(
                            payload = ticketUri,
                            contentDescription = stringResource(R.string.pair_title),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = droprId,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.pair_remember_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    if (ticketUri.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                if (cm != null && runCatching {
                                        cm.setPrimaryClip(ClipData.newPlainText("Dropr Pair Link", ticketUri))
                                    }.isSuccess
                                ) {
                                    Toast.makeText(context, R.string.pair_link_copied, Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = CircleShape,
                        ) {
                            Text(stringResource(R.string.pair_copy_link))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onOpenQrScanner,
                        shape = CircleShape,
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pair_open_scanner_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.QrCodeScanner,
                            contentDescription = null,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.qr_scanner_action))
                    }
                }

                1 -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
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
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pair_paste_ticket_input"),
                        )
                        Button(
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
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(
                            value = hostInput,
                            onValueChange = { hostInput = it },
                            label = { Text(stringResource(R.string.pair_manual_host)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = portInput,
                            onValueChange = { portInput = it.filter(Char::isDigit) },
                            label = { Text(stringResource(R.string.pair_manual_port)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = tokenInput,
                            onValueChange = { tokenInput = it },
                            label = { Text(stringResource(R.string.pair_manual_token)) },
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
                            contentPadding = PaddingValues(vertical = 14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.pair_connect))
                        }
                    }
                }

                2 -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.pair_hotspot_warning),
                            style = MaterialTheme.typography.bodyMedium,
                            color = StatusWaiting,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    when {
                        hotspotState.isActive && hotspotState.ticket != null -> {
                            QrCodeImage(
                                payload = hotspotState.ticket.toUriString(),
                                contentDescription = stringResource(R.string.pair_tab_hotspot),
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = stringResource(
                                    R.string.pair_hotspot_active,
                                    hotspotState.secondsRemaining,
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = StatusConnected,
                            )
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(
                                onClick = onStopHotspot,
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.pair_stop_hotspot))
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
                                enabled = !hotspotState.isStarting,
                                shape = CircleShape,
                                contentPadding = PaddingValues(vertical = 14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("start_hotspot_button"),
                            ) {
                                Text(stringResource(R.string.pair_start_hotspot))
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
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = confirmation.sixDigitCode.chunked(3).joinToString(" "),
                fontSize = 36.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                letterSpacing = 4.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 18.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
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
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.action_accept))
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
