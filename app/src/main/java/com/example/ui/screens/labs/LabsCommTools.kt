package com.example.ui.screens.labs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeDown
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Mouse
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.DroprCyan
import com.example.ui.theme.DroprEmerald
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/**
 * #1 LAN Clipboard Sync — read current clipboard or paste/type a snippet,
 * keep a session history, and send directly to nearby Dropr device.
 */
@Composable
fun ClipboardSyncToolView(
    onSendTextNote: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    val history = remember { mutableStateListOf<String>() }

    val readClipboard = {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = cm?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
        if (clip.isEmpty()) {
            Toast.makeText(context, R.string.labs_clip_empty, Toast.LENGTH_SHORT).show()
        } else {
            text = clip
        }
    }

    val copyToClipboard: (String) -> Unit = { value ->
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (cm != null && runCatching {
                cm.setPrimaryClip(ClipData.newPlainText("Dropr Clip", value))
            }.isSuccess
        ) {
            Toast.makeText(context, R.string.labs_qr_copied, Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(
            onClick = readClipboard,
            shape = CircleShape,
            contentPadding = PaddingValues(vertical = 12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("labs_clip_read_button"),
        ) {
            Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.labs_clip_read))
        }

        OutlinedTextField(
            value = text,
            onValueChange = { if (it.length <= 2000) text = it },
            minLines = 3,
            maxLines = 5,
            shape = RoundedCornerShape(16.dp),
            placeholder = { Text(stringResource(R.string.labs_qr_hint)) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("labs_clip_input"),
        )

        Button(
            onClick = {
                val payload = text.trim()
                if (payload.isNotEmpty()) {
                    history.remove(payload)
                    history.add(0, payload)
                    onSendTextNote(payload)
                }
            },
            enabled = text.isNotBlank(),
            shape = CircleShape,
            contentPadding = PaddingValues(vertical = 13.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("labs_clip_send_button"),
        ) {
            Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.labs_clip_send))
        }

        if (history.isNotEmpty()) {
            Text(
                text = stringResource(R.string.labs_clip_history),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            history.take(5).forEach { entry ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = entry,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { text = entry },
                        )
                        IconButton(onClick = { copyToClipboard(entry) }) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = stringResource(R.string.labs_qr_copy),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class LocalChatMessage(
    val body: String,
    val timestampMs: Long,
    val roomCode: String,
)

/**
 * #2 Offline Chat v místnosti — local room message feed tied to activeRoomCode,
 * dispatching messages through the real Dropr text-note channel.
 */
@Composable
fun RoomChatToolView(
    activeRoomCode: String?,
    peersInRoomCount: Int,
    onOpenRoomSetup: () -> Unit,
    onSendTextNote: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val messages = remember(activeRoomCode) { mutableStateListOf<LocalChatMessage>() }
    var draft by remember { mutableStateOf("") }
    val timeFmt = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (activeRoomCode.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.labs_chat_no_room),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(
                        onClick = onOpenRoomSetup,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.labs_tool_room))
                    }
                }
            }
            return@Column
        }

        Surface(
            shape = CircleShape,
            color = DroprEmerald.copy(alpha = 0.14f),
        ) {
            Text(
                text = "$activeRoomCode · ${stringResource(R.string.labs_room_peers_in_room, peersInRoomCount)}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = DroprEmerald,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp),
        ) {
            if (messages.isEmpty()) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.labs_chat_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    messages.takeLast(5).forEach { msg ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Text(text = msg.body, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = timeFmt.format(Date(msg.timestampMs)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { if (it.length <= 500) draft = it },
                placeholder = { Text(stringResource(R.string.labs_chat_input_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("labs_chat_input"),
            )
            FilledTonalIconButton(
                onClick = {
                    val clean = draft.trim()
                    if (clean.isNotEmpty()) {
                        messages.add(LocalChatMessage(clean, System.currentTimeMillis(), activeRoomCode))
                        draft = ""
                        onSendTextNote("[room:$activeRoomCode] $clean")
                    }
                },
                enabled = draft.isNotBlank(),
                modifier = Modifier
                    .size(48.dp)
                    .testTag("labs_chat_send_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Send,
                    contentDescription = stringResource(R.string.labs_chat_send),
                )
            }
        }
    }
}

/**
 * #3 Vzdálený ovladač pro PC — touch surface + media/presentation controls
 * sending structured `dropr-cmd:` control packets through the real Dropr channel.
 */
@Composable
fun PcRemoteToolView(
    onSendCommand: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var lastCmd by remember { mutableStateOf<String?>(null) }
    var accDx by remember { mutableFloatStateOf(0f) }
    var accDy by remember { mutableFloatStateOf(0f) }

    val dispatch: (String) -> Unit = { cmd ->
        lastCmd = cmd
        onSendCommand("dropr-cmd:$cmd")
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(22.dp))
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDrag = { change, dragAmount ->
                            change.consume()
                            accDx += dragAmount.x
                            accDy += dragAmount.y
                        },
                        onDragEnd = {
                            val dx = accDx.roundToInt()
                            val dy = accDy.roundToInt()
                            accDx = 0f
                            accDy = 0f
                            if (dx != 0 || dy != 0) {
                                dispatch("move:$dx,$dy")
                            }
                        },
                    )
                }
                .testTag("labs_remote_trackpad"),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Mouse,
                    contentDescription = stringResource(R.string.labs_remote_trackpad),
                    tint = DroprCyan,
                    modifier = Modifier.size(30.dp),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.labs_remote_trackpad),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = { dispatch("click:left") },
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("labs_remote_left_click"),
            ) {
                Text(stringResource(R.string.labs_remote_left))
            }
            FilledTonalButton(
                onClick = { dispatch("click:right") },
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("labs_remote_right_click"),
            ) {
                Text(stringResource(R.string.labs_remote_right))
            }
        }

        // Media & volume control strip
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { dispatch("media:prev") }) {
                    Icon(Icons.Outlined.SkipPrevious, contentDescription = "Previous")
                }
                IconButton(onClick = { dispatch("media:play_pause") }) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = "Play/Pause")
                }
                IconButton(onClick = { dispatch("media:next") }) {
                    Icon(Icons.Outlined.SkipNext, contentDescription = "Next")
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(24.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                )
                IconButton(onClick = { dispatch("vol:down") }) {
                    Icon(Icons.AutoMirrored.Outlined.VolumeDown, contentDescription = "Volume down")
                }
                IconButton(onClick = { dispatch("vol:up") }) {
                    Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = "Volume up")
                }
            }
        }

        // Presentation slide arrows
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { dispatch("key:left") },
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, contentDescription = "Prev slide")
            }
            OutlinedButton(
                onClick = { dispatch("key:right") },
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = "Next slide")
            }
        }

        Text(
            text = lastCmd?.let { stringResource(R.string.labs_remote_last_cmd, it) }
                ?: stringResource(R.string.labs_remote_target_hint),
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
