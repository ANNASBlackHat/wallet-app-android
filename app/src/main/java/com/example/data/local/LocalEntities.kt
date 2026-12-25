package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

object LocalCaptureStatus {
    const val NEW = "NEW"
    const val PARSED = "PARSED"
    const val SYNCED = "SYNCED"
    const val DUPLICATE = "DUPLICATE"
    const val IGNORED = "IGNORED"
    const val FAILED = "FAILED"
}

@Entity(tableName = "raw_captures")
data class RawCaptureEntity(
    @PrimaryKey val id: String,
    val sourcePackage: String,
    val sbnKey: String,
    val title: String,
    val text: String,
    val postedAt: Long,
    val locationLat: Double? = null,
    val locationLng: Double? = null,
    val locationAccuracyM: Float? = null,
    val locationAgeMs: Long? = null,
    val status: String = LocalCaptureStatus.NEW,
    val attempts: Int = 0,
    val lastError: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val parsedAmount: Double? = null,
    val parsedMerchant: String? = null,
    val parsedType: String? = null,
    val parsedConfidence: Double? = null,
    val parserId: String? = null,
    val parserVersion: Int = 1,
    val duplicateOf: String? = null,
    val expenseId: String? = null
)

@Entity(tableName = "sniffer_events")
data class SnifferEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sourcePackage: String,
    val sbnKey: String,
    val title: String,
    val text: String,
    val postedAt: Long
)

@Entity(tableName = "cached_rules")
data class CachedRuleEntity(
    @PrimaryKey val id: String,
    val jsonPayload: String,
    val priority: Int,
    val enabled: Boolean
)
