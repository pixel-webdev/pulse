package com.pixelwebdev.pulse.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {
    @Query("SELECT * FROM sessions WHERE state = 'finished' ORDER BY startedAt DESC")
    fun observeFinished(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions WHERE id = :id")
    fun observe(id: Long): Flow<SessionEntity?>

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun get(id: Long): SessionEntity?

    @Query("SELECT * FROM sessions WHERE state != 'finished' ORDER BY startedAt DESC LIMIT 1")
    suspend fun openSession(): SessionEntity?

    @Query("SELECT * FROM samples WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    fun observeSamples(sessionId: Long): Flow<List<SampleEntity>>

    @Query("SELECT * FROM samples WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    suspend fun samples(sessionId: Long): List<SampleEntity>

    @Insert
    suspend fun insertSession(session: SessionEntity): Long

    @Insert
    suspend fun insertSample(sample: SampleEntity)

    @Insert
    suspend fun insertSamples(samples: List<SampleEntity>)

    @Query(
        """
        UPDATE sessions SET
            updatedAt = :updatedAt,
            elapsedMs = :elapsedMs,
            avgBpm = :avgBpm,
            maxBpm = :maxBpm,
            minBpm = :minBpm,
            restMs = :restMs,
            fatBurnMs = :fatBurnMs,
            cardioMs = :cardioMs,
            peakMs = :peakMs,
            sampleCount = :sampleCount,
            state = :state
        WHERE id = :id
        """,
    )
    suspend fun updateProgress(
        id: Long,
        updatedAt: Long,
        elapsedMs: Long,
        avgBpm: Int,
        maxBpm: Int,
        minBpm: Int,
        restMs: Long,
        fatBurnMs: Long,
        cardioMs: Long,
        peakMs: Long,
        sampleCount: Int,
        state: String,
    )

    @Query(
        """
        UPDATE sessions SET
            endedAt = :endedAt,
            updatedAt = :endedAt,
            elapsedMs = :elapsedMs,
            avgBpm = :avgBpm,
            maxBpm = :maxBpm,
            minBpm = :minBpm,
            restMs = :restMs,
            fatBurnMs = :fatBurnMs,
            cardioMs = :cardioMs,
            peakMs = :peakMs,
            sampleCount = :sampleCount,
            state = 'finished'
        WHERE id = :id
        """,
    )
    suspend fun finish(
        id: Long,
        endedAt: Long,
        elapsedMs: Long,
        avgBpm: Int,
        maxBpm: Int,
        minBpm: Int,
        restMs: Long,
        fatBurnMs: Long,
        cardioMs: Long,
        peakMs: Long,
        sampleCount: Int,
    )

    @Query("DELETE FROM sessions WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT COUNT(*) FROM sessions WHERE source = 'demo'")
    suspend fun demoCount(): Int
}
