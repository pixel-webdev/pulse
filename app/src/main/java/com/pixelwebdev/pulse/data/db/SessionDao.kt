package com.pixelwebdev.pulse.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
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

}

@Dao
interface DailyDao {
    @Query("SELECT DISTINCT day FROM daily_samples ORDER BY day DESC")
    fun observeDays(): Flow<List<String>>

    @Query("SELECT * FROM daily_samples WHERE day = :day ORDER BY timestamp ASC")
    fun observeDay(day: String): Flow<List<DailySampleEntity>>

    @Query("SELECT * FROM daily_samples WHERE day = :day ORDER BY timestamp ASC")
    suspend fun day(day: String): List<DailySampleEntity>

    @Query("SELECT * FROM daily_samples ORDER BY timestamp ASC")
    suspend fun all(): List<DailySampleEntity>

    @Query("SELECT DISTINCT day FROM daily_samples")
    suspend fun days(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(sample: DailySampleEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(samples: List<DailySampleEntity>)

    @Query("DELETE FROM daily_samples WHERE day IN (:days)")
    suspend fun deleteDays(days: List<String>)

    @Query(
        """
        SELECT day AS day,
               COUNT(*) AS sampleCount,
               MIN(bpm) AS minBpm,
               MAX(bpm) AS maxBpm,
               CAST(ROUND(AVG(bpm)) AS INTEGER) AS avgBpm,
               MIN(timestamp) AS startMs,
               MAX(timestamp) AS endMs,
               IFNULL(SUM(CASE WHEN nextDay = day
                               THEN MIN(MAX(nextTs - timestamp, 0), 2500)
                               ELSE 0 END), 0) AS recordedMs
        FROM (
            SELECT d.day AS day, d.bpm AS bpm, d.timestamp AS timestamp,
                   (SELECT n.timestamp FROM daily_samples n
                    WHERE n.epochSecond > d.epochSecond
                    ORDER BY n.epochSecond LIMIT 1) AS nextTs,
                   (SELECT n.day FROM daily_samples n
                    WHERE n.epochSecond > d.epochSecond
                    ORDER BY n.epochSecond LIMIT 1) AS nextDay
            FROM daily_samples d
        )
        GROUP BY day
        ORDER BY day DESC
        """,
    )
    fun observeSummary(): Flow<List<DayAggregate>>

    @Query(
        """
        SELECT day AS day, zone AS zone, COUNT(*) AS sampleCount
        FROM daily_samples
        GROUP BY day, zone
        """,
    )
    fun observeZoneCounts(): Flow<List<ZoneAggregate>>

    @Query(
        """
        SELECT COUNT(*) AS sampleCount,
               IFNULL(MIN(timestamp), 0) AS startMs,
               IFNULL(MAX(timestamp), 0) AS endMs
        FROM daily_samples
        WHERE day = :day
        """,
    )
    suspend fun totals(day: String): DayTotals
}

data class DayAggregate(
    val day: String,
    val sampleCount: Int,
    val minBpm: Int,
    val maxBpm: Int,
    val avgBpm: Int,
    val startMs: Long,
    val endMs: Long,
    /** Sum of the gaps between consecutive rows, each capped at [com.pixelwebdev.pulse.domain.DailyLog.MAX_GAP_MS]. */
    val recordedMs: Long,
)

data class ZoneAggregate(
    val day: String,
    val zone: String,
    val sampleCount: Int,
)

data class DayTotals(
    val sampleCount: Int,
    val startMs: Long,
    val endMs: Long,
)
