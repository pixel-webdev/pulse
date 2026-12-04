package com.pixelwebdev.pulse.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val startedAt: Long,
    val endedAt: Long,
    val updatedAt: Long,
    val elapsedMs: Long,
    val age: Int,
    val maxHr: Int,
    val avgBpm: Int,
    val maxBpm: Int,
    val minBpm: Int,
    val restMs: Long,
    val fatBurnMs: Long,
    val cardioMs: Long,
    val peakMs: Long,
    val sampleCount: Int,
    val source: String,
    val deviceName: String?,
    val deviceAddress: String?,
    val state: String,
)

@Entity(
    tableName = "samples",
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("sessionId")],
)
data class SampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val timestamp: Long,
    val bpm: Int,
    val zone: String,
    val rr: String,
)

@Entity(
    tableName = "daily_samples",
    indices = [
        Index(value = ["epochSecond"], unique = true),
        Index("day"),
    ],
)
data class DailySampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: String,
    val epochSecond: Long,
    val timestamp: Long,
    val bpm: Int,
    val rr: String,
    val zone: String,
    val sessionId: Long?,
)
