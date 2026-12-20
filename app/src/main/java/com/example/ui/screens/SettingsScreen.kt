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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.core.prefs.ReceivePolicy
import com.example.core.prefs.SaveDestinationMode
import com.example.core.prefs.UserPreferences
import com.example.ui.components.DroprBrandMark
import com.example.ui.components.DroprMarkMode
import com.example.ui.components.DroprModalSheet
import com.example.ui.theme.StatusConnected

/**
 * Clean, offline-first Settings screen with:
 * 1. Device identity card (name, Dropr ID, copy SHA-256 fingerprint, Wake/Sleep switch)
 * 2. Who can send (paired only vs nearby everyone)
 * 3. Storage folder (SAF picker + default type buckets)
 * 4. Experience, security & tools (haptics, biometrics, QR scanner shortcut, Dropr Labs)
 * 5. About & policies
 */
@Composable
fun SettingsScreen(
    droprId: String,
    fullFingerprintHex: String,
    preferences: UserPreferences,
    isAwake: Boolean = true,
    onTogglePower: () -> Unit = {},
    onOpenQrScanner: () -> Unit = {},
    onSelectPolicy: (ReceivePolicy) -> Unit,
    onSelectSaveMode: (SaveDestinationMode) -> Unit,
    onUpdateDeviceName: (String) -> Unit,
    onPickStorageFolder: () -> Unit,
    onResetStorageFolder: () -> Unit,
    onToggleHaptics: (Boolean) -> Unit,
    onToggleBiometrics: (Boolean) -> Unit,
    onToggleLabs: (Boolean) -> Unit,
    onOpenLabs: () -> Unit,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val copiedMsg = stringResource(R.string.settings_fingerprint_copied)
    var showRenameDialog by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 14.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Top header with live status pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                val statusColor = if (isAwake) StatusConnected else MaterialTheme.colorScheme.outline
                Surface(
                    shape = CircleShape,
                    color = statusColor.copy(alpha = 0.14f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(statusColor, CircleShape),
                        )
                        Text(
                            text = stringResource(
                                if (isAwake) R.string.tile_state_awake else R.string.tile_state_sleeping
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = statusColor,
                        )
                    }
                }
            }

            // Card 1: Device identity + Wake/Sleep power toggle
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        DroprBrandMark(
                            badgeSize = 46.dp,
                            mode = if (isAwake) DroprMarkMode.BREATHE else DroprMarkMode.IDLE,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = preferences.deviceName,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("settings_device_name_value"),
                            )
                            Text(
                                text = droprId,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("settings_dropr_id"),
                            )
                        }
                        IconButton(
                            onClick = { showRenameDialog = true },
                            modifier = Modifier.testTag("edit_device_name_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = stringResource(R.string.action_edit),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        IconButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                if (cm != null && runCatching {
                                        cm.setPrimaryClip(ClipData.newPlainText("Dropr Fingerprint", fullFingerprintHex))
                                    }.isSuccess
                                ) {
                                    Toast.makeText(context, copiedMsg, Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.testTag("copy_fingerprint_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = stringResource(R.string.settings_copy_fingerprint),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    SettingsToggleRow(
                        icon = Icons.Outlined.PowerSettingsNew,
                        title = stringResource(R.string.settings_power_title),
                        subtitle = stringResource(
                            if (isAwake) R.string.settings_power_desc_on else R.string.settings_power_desc_off
                        ),
                        checked = isAwake,
                        onCheckedChange = { onTogglePower() },
                        testTag = "settings_power_switch",
                    )
                }
            }

            // Card 2: Who can send
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Outlined.Shield,
                        title = stringResource(R.string.settings_who_title),
                    )
                    Spacer(Modifier.height(12.dp))
                    PolicyOptionRow(
                        label = stringResource(R.string.settings_policy_paired),
                        selected = preferences.receivePolicy == ReceivePolicy.PAIRED_ONLY,
                        onClick = { onSelectPolicy(ReceivePolicy.PAIRED_ONLY) },
                        testTag = "policy_paired_radio",
                    )
                    Spacer(Modifier.height(6.dp))
                    PolicyOptionRow(
                        label = stringResource(R.string.settings_policy_nearby),
                        selected = preferences.receivePolicy == ReceivePolicy.NEARBY_EVERYONE,
                        onClick = { onSelectPolicy(ReceivePolicy.NEARBY_EVERYONE) },
                        testTag = "policy_nearby_radio",
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.settings_identity_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Card 3: Storage destination (automatic Downloads/Dropr, by type, or custom SAF folder)
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Outlined.Folder,
                        title = stringResource(R.string.settings_storage_title),
                    )
                    Spacer(Modifier.height(12.dp))
                    StorageOptionRow(
                        title = stringResource(R.string.settings_storage_mode_downloads),
                        subtitle = stringResource(R.string.settings_storage_mode_downloads_desc),
                        selected = preferences.saveMode == SaveDestinationMode.DOWNLOADS,
                        onClick = { onSelectSaveMode(SaveDestinationMode.DOWNLOADS) },
                        testTag = "storage_mode_downloads_radio",
                    )
                    Spacer(Modifier.height(6.dp))
                    StorageOptionRow(
                        title = stringResource(R.string.settings_storage_mode_by_type),
                        subtitle = stringResource(R.string.settings_storage_default),
                        selected = preferences.saveMode == SaveDestinationMode.BY_TYPE,
                        onClick = { onSelectSaveMode(SaveDestinationMode.BY_TYPE) },
                        testTag = "storage_mode_by_type_radio",
                    )
                    Spacer(Modifier.height(6.dp))
                    StorageOptionRow(
                        title = stringResource(R.string.settings_storage_mode_custom),
                        subtitle = preferences.saveFolderLabel
                            ?: stringResource(R.string.settings_storage_mode_custom_desc),
                        selected = preferences.saveMode == SaveDestinationMode.CUSTOM_FOLDER,
                        onClick = {
                            if (preferences.saveTreeUri.isNullOrBlank()) {
                                onPickStorageFolder()
                            } else {
                                onSelectSaveMode(SaveDestinationMode.CUSTOM_FOLDER)
                            }
                        },
                        testTag = "storage_mode_custom_radio",
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            onClick = onPickStorageFolder,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                            modifier = Modifier.testTag("pick_storage_folder_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(stringResource(R.string.settings_storage_pick))
                        }
                        if (preferences.saveTreeUri != null) {
                            TextButton(onClick = onResetStorageFolder) {
                                Text(stringResource(R.string.settings_storage_reset))
                            }
                        }
                    }
                }
            }

            // Card 4: Experience, biometrics, quick scanner & Dropr Labs
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SettingsSectionHeader(
                        icon = Icons.Outlined.Vibration,
                        title = stringResource(R.string.settings_haptics_title),
                    )
                    SettingsToggleRow(
                        icon = Icons.Outlined.Vibration,
                        title = stringResource(R.string.settings_haptics_toggle),
                        subtitle = stringResource(R.string.settings_haptics_desc),
                        checked = preferences.hapticsEnabled,
                        onCheckedChange = onToggleHaptics,
                        testTag = "settings_haptics_switch",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    SettingsToggleRow(
                        icon = Icons.Outlined.Fingerprint,
                        title = stringResource(R.string.settings_biometric_toggle),
                        subtitle = stringResource(R.string.settings_biometric_desc),
                        checked = preferences.biometricUnknownSender,
                        onCheckedChange = onToggleBiometrics,
                        testTag = "settings_biometric_switch",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    // Quick action row to open the offline QR pairing scanner
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onOpenQrScanner)
                            .heightIn(min = 52.dp)
                            .padding(vertical = 6.dp)
                            .testTag("settings_open_qr_scanner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.QrCodeScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.qr_scanner_action),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = stringResource(R.string.settings_qr_shortcut_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    SettingsToggleRow(
                        icon = Icons.Outlined.Science,
                        title = stringResource(R.string.labs_toggle_title),
                        subtitle = stringResource(R.string.labs_toggle_desc),
                        checked = preferences.droprLabsEnabled,
                        onCheckedChange = onToggleLabs,
                        testTag = "settings_labs_switch",
                    )
                    if (preferences.droprLabsEnabled) {
                        FilledTonalButton(
                            onClick = onOpenLabs,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                            modifier = Modifier.testTag("open_labs_button"),
                        ) {
                            Text(stringResource(R.string.labs_open_button))
                        }
                    }
                }
            }

            // Card 5: Policies & licenses
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .clickable(onClick = onOpenAbout)
                    .testTag("settings_about_card"),
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_about_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(R.string.settings_about_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showRenameDialog) {
        var draftName by remember(preferences.deviceName) {
            mutableStateOf(preferences.deviceName)
        }
        DroprModalSheet(
            title = stringResource(R.string.settings_device_name_label),
            icon = Icons.Outlined.Edit,
            onDismiss = { showRenameDialog = false },
        ) {
            OutlinedTextField(
                value = draftName,
                onValueChange = { if (it.length <= 32) draftName = it },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rename_own_device_input"),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { showRenameDialog = false },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                Button(
                    onClick = {
                        val clean = draftName.trim()
                        if (clean.isNotEmpty()) {
                            onUpdateDeviceName(clean)
                        }
                        showRenameDialog = false
                    },
                    enabled = draftName.isNotBlank(),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("save_own_device_name_button"),
                ) {
                    Text(stringResource(R.string.action_save))
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionHeader(
    icon: ImageVector,
    title: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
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
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun PolicyOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun StorageOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(21.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}
