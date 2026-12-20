package com.example.core.storage

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

enum class DeviceKind { PHONE, TABLET, DESKTOP }

@Entity(tableName = "paired_devices")
data class PairedDeviceEntity(
    @PrimaryKey val droprId: String,
    val name: String,
    val deviceKind: String = DeviceKind.PHONE.name,
    val fingerprintSha256: String,
    val lastSeenMs: Long,
    val autoAccept: Boolean = false,
)

@Entity(tableName = "received_files")
data class ReceivedFileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256: String,
    val senderId: String,
    val senderName: String,
    val savedLocationLabel: String,
    val savedUri: String,
    val receivedAtMs: Long,
)

@Dao
interface PairedDeviceDao {
    @Query("SELECT * FROM paired_devices ORDER BY lastSeenMs DESC, name ASC")
    fun observeAll(): Flow<List<PairedDeviceEntity>>

    @Query("SELECT * FROM paired_devices WHERE droprId = :id LIMIT 1")
    suspend fun getById(id: String): PairedDeviceEntity?

    @Query("SELECT * FROM paired_devices WHERE fingerprintSha256 = :fp LIMIT 1")
    suspend fun getByFingerprint(fp: String): PairedDeviceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(device: PairedDeviceEntity)

    @Query("UPDATE paired_devices SET autoAccept = :enabled WHERE droprId = :id")
    suspend fun setAutoAccept(id: String, enabled: Boolean)

    @Query("UPDATE paired_devices SET name = :name, deviceKind = :deviceKind, autoAccept = :autoAccept WHERE droprId = :id")
    suspend fun updateDetails(id: String, name: String, deviceKind: String, autoAccept: Boolean)

    @Query("UPDATE paired_devices SET lastSeenMs = :timestamp WHERE droprId = :id")
    suspend fun updateLastSeen(id: String, timestamp: Long)

    @Query("DELETE FROM paired_devices WHERE droprId = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ReceivedFileDao {
    @Query("SELECT * FROM received_files ORDER BY receivedAtMs DESC")
    fun observeAll(): Flow<List<ReceivedFileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(file: ReceivedFileEntity): Long

    @Query("DELETE FROM received_files WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)
}

@Database(
    entities = [PairedDeviceEntity::class, ReceivedFileEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class DroprDatabase : RoomDatabase() {
    abstract fun pairedDeviceDao(): PairedDeviceDao
    abstract fun receivedFileDao(): ReceivedFileDao

    companion object {
        @Volatile
        private var instance: DroprDatabase? = null

        fun get(context: Context): DroprDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    DroprDatabase::class.java,
                    "dropr.db",
                ).build().also { instance = it }
            }
    }
}
