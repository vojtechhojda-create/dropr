package com.example.ui.screens.labs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.labs.LanSpeedTest
import com.example.core.labs.MiniDriveStatus
import com.example.core.labs.MiniLanDriveServer
import com.example.core.labs.SpeedTestResult
import com.example.core.labs.SpeedTestSample
import com.example.core.labs.WifiQrFormatter
import com.example.core.labs.WifiSecurityType
import com.example.ui.components.QrCodeImage
import com.example.ui.theme.DroprCyan
import com.example.ui.theme.DroprEmerald
import com.example.ui.theme.StatusError
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * #5 Wi-Fi QR Card — generate standard `WIFI:T:...;S:...;P:...;;` QR code for instant sharing.
 */
@Composable
fun WifiQrToolView(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var ssid by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var security by remember { mutableStateOf(WifiSecurityType.WPA) }
    var hidden by remember { mutableStateOf(false) }

    val payload = remember(ssid, password, security, hidden) {
        WifiQrFormatter.format(ssid, password, security, hidden)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        OutlinedTextField(
            value = ssid,
            onValueChange = { if (it.length <= 64) ssid = it },
            label = { Text(stringResource(R.string.labs_wifi_ssid)) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("labs_wifi_ssid_input"),
        )

        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            val entries = WifiSecurityType.entries
            entries.forEachIndexed { idx, type ->
                SegmentedButton(
                    selected = security == type,
                    onClick = { security = type },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = entries.size),
                ) {
                    Text(if (type == WifiSecurityType.WPA) "WPA" else type.label, maxLines = 1)
                }
            }
        }

        if (security != WifiSecurityType.OPEN) {
            OutlinedTextField(
                value = password,
                onValueChange = { if (it.length <= 64) password = it },
                label = { Text(stringResource(R.string.labs_wifi_password)) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("labs_wifi_password_input"),
            )
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.labs_wifi_hidden), style = MaterialTheme.typography.bodyMedium)
                Switch(checked = hidden, onCheckedChange = { hidden = it })
            }
        }

        if (payload.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    QrCodeImage(
                        payload = payload,
                        contentDescription = stringResource(R.string.labs_tool_wifi_qr),
                    )
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            if (cm != null && runCatching {
                                    cm.setPrimaryClip(ClipData.newPlainText("Wi-Fi QR", payload))
                                }.isSuccess
                            ) {
                                Toast.makeText(context, R.string.labs_qr_copied, Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = CircleShape,
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.labs_wifi_copy_payload))
                    }
                }
            }
        }
    }
}

/**
 * #7 LAN Speedtest — real TCP stream throughput & RTT/jitter benchmark with calm Canvas bar chart.
 */
@Composable
fun LanSpeedTestToolView(
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var samples by remember { mutableStateOf<List<SpeedTestSample>>(emptyList()) }
    var result by remember { mutableStateOf<SpeedTestResult?>(null) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp),
        ) {
            val barColor = DroprCyan
            val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                val maxSlots = 8
                val gap = 8.dp.toPx()
                val slotWidth = ((size.width - gap * (maxSlots - 1)) / maxSlots).coerceAtLeast(4f)
                val maxVal = (samples.maxOfOrNull { it.mbPerSec } ?: 1f).coerceAtLeast(1f)
                for (i in 0 until maxSlots) {
                    val x = i * (slotWidth + gap)
                    drawRoundRect(
                        color = trackColor,
                        topLeft = Offset(x, 0f),
                        size = Size(slotWidth, size.height),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                    )
                    val s = samples.getOrNull(i)
                    if (s != null) {
                        val h = (s.mbPerSec / maxVal * size.height).coerceIn(6.dp.toPx(), size.height)
                        drawRoundRect(
                            color = barColor.copy(alpha = 0.85f),
                            topLeft = Offset(x, size.height - h),
                            size = Size(slotWidth, h),
                            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                        )
                    }
                }
            }
        }

        if (running) {
            LinearProgressIndicator(
                progress = { progress },
                color = DroprCyan,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
            )
        }

        result?.let { r ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetricTile(
                    label = stringResource(R.string.labs_speed_avg),
                    value = String.format(Locale.US, "%.0f MB/s", r.averageMbPerSec),
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = stringResource(R.string.labs_speed_peak),
                    value = String.format(Locale.US, "%.0f MB/s", r.peakMbPerSec),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetricTile(
                    label = stringResource(R.string.labs_speed_latency),
                    value = String.format(Locale.US, "%.2f ms", r.latencyMs),
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = stringResource(R.string.labs_speed_jitter),
                    value = String.format(Locale.US, "%.2f ms", r.jitterMs),
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Button(
            onClick = {
                scope.launch {
                    running = true
                    progress = 0f
                    samples = emptyList()
                    result = null
                    runCatching {
                        LanSpeedTest.runLocalLoopback { p, list ->
                            progress = p
                            samples = list
                        }
                    }.onSuccess { result = it }
                    running = false
                }
            },
            enabled = !running,
            shape = CircleShape,
            contentPadding = PaddingValues(vertical = 13.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("labs_speedtest_run_button"),
        ) {
            Icon(Icons.Outlined.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(if (running) R.string.labs_speed_running else R.string.labs_speed_start),
            )
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * #9 Mini LAN Drive — embedded PIN-protected local HTTP server for user-picked files.
 */
@Composable
fun MiniLanDriveToolView(
    isWifiConnected: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var status by remember { mutableStateOf(MiniDriveStatus()) }
    val server = remember {
        MiniLanDriveServer(context.applicationContext) { updated ->
            status = updated
        }
    }

    DisposableEffect(Unit) {
        onDispose { server.stop() }
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            val entries = server.resolveEntries(uris)
            server.start(entries)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!isWifiConnected) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.labs_drive_no_wifi),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }

        if (status.isRunning && status.url != null) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    QrCodeImage(
                        payload = status.url!!,
                        contentDescription = stringResource(R.string.labs_tool_drive),
                    )
                    Text(
                        text = status.url!!,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Surface(
                        shape = CircleShape,
                        color = DroprEmerald.copy(alpha = 0.14f),
                    ) {
                        Text(
                            text = "${stringResource(R.string.labs_drive_pin)}: ${status.pin}",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = DroprEmerald,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.labs_drive_downloads, status.downloadCount),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Button(
                onClick = { server.stop() },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = StatusError.copy(alpha = 0.16f),
                    contentColor = StatusError,
                ),
                contentPadding = PaddingValues(vertical = 13.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("labs_drive_stop_button"),
            ) {
                Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.labs_drive_stop))
            }
        } else {
            Button(
                onClick = { runCatching { filePicker.launch(arrayOf("*/*")) } },
                enabled = isWifiConnected,
                shape = CircleShape,
                contentPadding = PaddingValues(vertical = 13.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("labs_drive_start_button"),
            ) {
                Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.labs_drive_pick))
            }
        }
    }
}
