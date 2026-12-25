package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface RawCaptureDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(capture: RawCaptureEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(capture: RawCaptureEntity)

    @Query("SELECT * FROM raw_captures WHERE status = 'NEW' ORDER BY postedAt ASC")
    suspend fun getPendingNewCaptures(): List<RawCaptureEntity>

    @Query("SELECT * FROM raw_captures WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): RawCaptureEntity?

    @Query("SELECT * FROM raw_captures WHERE postedAt >= :sinceMs AND status IN ('PARSED', 'SYNCED') ORDER BY postedAt ASC")
    suspend fun getRecentProcessedSince(sinceMs: Long): List<RawCaptureEntity>

    @Query("SELECT * FROM raw_captures ORDER BY postedAt DESC LIMIT 50")
    suspend fun getLatestFifty(): List<RawCaptureEntity>

    @Query("SELECT * FROM raw_captures WHERE status = 'FAILED' ORDER BY postedAt DESC")
    fun observeFailedCaptures(): Flow<List<RawCaptureEntity>>

    @Query("SELECT COUNT(*) FROM raw_captures WHERE status = 'NEW'")
    fun observePendingQueueCount(): Flow<Int>

    @Query("UPDATE raw_captures SET locationLat = :lat, locationLng = :lng, locationAccuracyM = :acc, locationAgeMs = :ageMs WHERE id = :id")
    suspend fun updateLocation(id: String, lat: Double, lng: Double, acc: Float, ageMs: Long)

    @Query("UPDATE raw_captures SET status = 'NEW', attempts = attempts + 1 WHERE id = :id")
    suspend fun requeueCapture(id: String)

    @Query("DELETE FROM raw_captures WHERE status = 'SYNCED' AND createdAt < :cutoffMs")
    suspend fun pruneSyncedOlderThan(cutoffMs: Long)

    @Query("DELETE FROM raw_captures")
    suspend fun deleteAll()
}

@Dao
interface SnifferDao {
    @Insert
    suspend fun insert(event: SnifferEventEntity)

    @Query("SELECT * FROM sniffer_events ORDER BY postedAt DESC LIMIT 100")
    fun observeRecent(): Flow<List<SnifferEventEntity>>

    @Query("DELETE FROM sniffer_events WHERE id NOT IN (SELECT id FROM sniffer_events ORDER BY postedAt DESC LIMIT 100)")
    suspend fun trimOld()

    @Query("DELETE FROM sniffer_events")
    suspend fun clearAll()
}

@Dao
interface CachedRuleDao {
    @Query("SELECT * FROM cached_rules WHERE enabled = 1 ORDER BY priority ASC")
    suspend fun getEnabledRules(): List<CachedRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rules: List<CachedRuleEntity>)

    @Query("DELETE FROM cached_rules")
    suspend fun clearAll()
}

@Database(
    entities = [RawCaptureEntity::class, SnifferEventEntity::class, CachedRuleEntity::class],
    version = 1,
    exportSchema = false
)
abstract class WalletLocalDatabase : RoomDatabase() {
    abstract fun rawCaptureDao(): RawCaptureDao
    abstract fun snifferDao(): SnifferDao
    abstract fun cachedRuleDao(): CachedRuleDao

    companion object {
        @Volatile
        private var INSTANCE: WalletLocalDatabase? = null

        fun getInstance(context: Context): WalletLocalDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WalletLocalDatabase::class.java,
                    "wallet_capture_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
