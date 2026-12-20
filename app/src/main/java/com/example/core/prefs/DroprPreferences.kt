package com.example.core.prefs

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.droprDataStore by preferencesDataStore(name = "dropr_settings")

enum class ReceivePolicy {
    PAIRED_ONLY,
    NEARBY_EVERYONE,
}

/**
 * Controls where incoming verified files are saved automatically:
 * - DOWNLOADS: everything goes directly into Downloads/Dropr (default, easiest to find)
 * - BY_TYPE: Pictures/Dropr, Documents/Dropr, Downloads/Dropr
 * - CUSTOM_FOLDER: user-selected SAF tree folder
 */
enum class SaveDestinationMode {
    DOWNLOADS,
    BY_TYPE,
    CUSTOM_FOLDER,
}

private fun defaultDeviceName(): String =
    runCatching { Build.MODEL }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Android"

data class UserPreferences(
    val deviceName: String = defaultDeviceName(),
    val receivePolicy: ReceivePolicy = ReceivePolicy.PAIRED_ONLY,
    val saveMode: SaveDestinationMode = SaveDestinationMode.DOWNLOADS,
    val saveTreeUri: String? = null,
    val saveFolderLabel: String? = null,
    val hapticsEnabled: Boolean = true,
    val biometricUnknownSender: Boolean = true,
    val biometricBeforeSend: Boolean = false,
    val droprLabsEnabled: Boolean = false,
)

class DroprPreferences(private val context: Context) {
    private object Keys {
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val RECEIVE_POLICY = stringPreferencesKey("receive_policy")
        val SAVE_MODE = stringPreferencesKey("save_mode")
        val SAVE_TREE_URI = stringPreferencesKey("save_tree_uri")
        val SAVE_FOLDER_LABEL = stringPreferencesKey("save_folder_label")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val BIOMETRIC_UNKNOWN_SENDER = booleanPreferencesKey("biometric_unknown_sender")
        val BIOMETRIC_BEFORE_SEND = booleanPreferencesKey("biometric_before_send")
        val DROPR_LABS_ENABLED = booleanPreferencesKey("dropr_labs_enabled")
    }

    val preferences: Flow<UserPreferences> = context.droprDataStore.data.map { prefs ->
        val policy = runCatching {
            ReceivePolicy.valueOf(prefs[Keys.RECEIVE_POLICY] ?: ReceivePolicy.PAIRED_ONLY.name)
        }.getOrDefault(ReceivePolicy.PAIRED_ONLY)

        val savedTree = prefs[Keys.SAVE_TREE_URI]
        val defaultMode = if (!savedTree.isNullOrBlank()) {
            SaveDestinationMode.CUSTOM_FOLDER
        } else {
            SaveDestinationMode.DOWNLOADS
        }
        val mode = runCatching {
            SaveDestinationMode.valueOf(prefs[Keys.SAVE_MODE] ?: defaultMode.name)
        }.getOrDefault(defaultMode)

        UserPreferences(
            deviceName = prefs[Keys.DEVICE_NAME]?.takeIf { it.isNotBlank() }
                ?: defaultDeviceName(),
            receivePolicy = policy,
            saveMode = if (mode == SaveDestinationMode.CUSTOM_FOLDER && savedTree.isNullOrBlank()) {
                SaveDestinationMode.DOWNLOADS
            } else {
                mode
            },
            saveTreeUri = savedTree,
            saveFolderLabel = prefs[Keys.SAVE_FOLDER_LABEL],
            hapticsEnabled = prefs[Keys.HAPTICS_ENABLED] ?: true,
            biometricUnknownSender = prefs[Keys.BIOMETRIC_UNKNOWN_SENDER] ?: true,
            biometricBeforeSend = prefs[Keys.BIOMETRIC_BEFORE_SEND] ?: false,
            droprLabsEnabled = prefs[Keys.DROPR_LABS_ENABLED] ?: false,
        )
    }

    suspend fun setReceivePolicy(policy: ReceivePolicy) {
        context.droprDataStore.edit { it[Keys.RECEIVE_POLICY] = policy.name }
    }

    suspend fun setSaveMode(mode: SaveDestinationMode) {
        context.droprDataStore.edit { it[Keys.SAVE_MODE] = mode.name }
    }

    suspend fun setSaveFolder(treeUri: String?, label: String?) {
        context.droprDataStore.edit { prefs ->
            if (treeUri == null) {
                prefs.remove(Keys.SAVE_TREE_URI)
                prefs.remove(Keys.SAVE_FOLDER_LABEL)
                if (prefs[Keys.SAVE_MODE] == SaveDestinationMode.CUSTOM_FOLDER.name) {
                    prefs[Keys.SAVE_MODE] = SaveDestinationMode.DOWNLOADS.name
                }
            } else {
                prefs[Keys.SAVE_TREE_URI] = treeUri
                if (label != null) prefs[Keys.SAVE_FOLDER_LABEL] = label
                prefs[Keys.SAVE_MODE] = SaveDestinationMode.CUSTOM_FOLDER.name
            }
        }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        context.droprDataStore.edit { it[Keys.HAPTICS_ENABLED] = enabled }
    }

    suspend fun setBiometricUnknownSender(enabled: Boolean) {
        context.droprDataStore.edit { it[Keys.BIOMETRIC_UNKNOWN_SENDER] = enabled }
    }

    suspend fun setDeviceName(name: String) {
        val clean = name.trim().take(32)
        if (clean.isNotEmpty()) {
            context.droprDataStore.edit { it[Keys.DEVICE_NAME] = clean }
        }
    }

    suspend fun setDroprLabsEnabled(enabled: Boolean) {
        context.droprDataStore.edit { it[Keys.DROPR_LABS_ENABLED] = enabled }
    }
}
