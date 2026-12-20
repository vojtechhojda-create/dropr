package com.example.core.storage

import com.example.core.prefs.DroprPreferences
import com.example.core.prefs.ReceivePolicy
import com.example.core.prefs.SaveDestinationMode
import com.example.core.prefs.UserPreferences
import kotlinx.coroutines.flow.Flow

/**
 * Single repository abstracting Room persistence and DataStore user preferences.
 */
class DroprRepository(
    private val deviceDao: PairedDeviceDao,
    private val receivedFileDao: ReceivedFileDao,
    private val preferencesStore: DroprPreferences,
) {
    val pairedDevices: Flow<List<PairedDeviceEntity>> = deviceDao.observeAll()
    val receivedFiles: Flow<List<ReceivedFileEntity>> = receivedFileDao.observeAll()
    val preferences: Flow<UserPreferences> = preferencesStore.preferences

    suspend fun getDeviceById(id: String): PairedDeviceEntity? = deviceDao.getById(id)

    suspend fun getDeviceByFingerprint(fp: String): PairedDeviceEntity? =
        deviceDao.getByFingerprint(fp)

    suspend fun savePairedDevice(device: PairedDeviceEntity) = deviceDao.upsert(device)

    suspend fun setAutoAccept(id: String, enabled: Boolean) = deviceDao.setAutoAccept(id, enabled)

    suspend fun updateDeviceDetails(id: String, name: String, deviceKind: String, autoAccept: Boolean) {
        val cleanName = name.trim().take(32)
        if (cleanName.isNotEmpty()) {
            deviceDao.updateDetails(id, cleanName, deviceKind, autoAccept)
        }
    }

    suspend fun touchLastSeen(id: String, timestamp: Long = System.currentTimeMillis()) =
        deviceDao.updateLastSeen(id, timestamp)

    suspend fun forgetDevice(id: String) = deviceDao.deleteById(id)

    suspend fun recordReceivedFile(file: ReceivedFileEntity): Long = receivedFileDao.insert(file)

    suspend fun deleteReceivedRecords(ids: List<Long>) {
        if (ids.isNotEmpty()) receivedFileDao.deleteByIds(ids)
    }

    suspend fun setReceivePolicy(policy: ReceivePolicy) = preferencesStore.setReceivePolicy(policy)

    suspend fun setSaveMode(mode: SaveDestinationMode) = preferencesStore.setSaveMode(mode)

    suspend fun setSaveFolder(treeUri: String?, label: String?) =
        preferencesStore.setSaveFolder(treeUri, label)

    suspend fun setHapticsEnabled(enabled: Boolean) = preferencesStore.setHapticsEnabled(enabled)

    suspend fun setBiometricUnknownSender(enabled: Boolean) =
        preferencesStore.setBiometricUnknownSender(enabled)

    suspend fun setDeviceName(name: String) = preferencesStore.setDeviceName(name)

    suspend fun setDroprLabsEnabled(enabled: Boolean) =
        preferencesStore.setDroprLabsEnabled(enabled)
}
