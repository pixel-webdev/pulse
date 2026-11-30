package com.pixelwebdev.pulse.data.demo

import androidx.room.withTransaction
import com.pixelwebdev.pulse.data.db.PulseDatabase
import com.pixelwebdev.pulse.data.db.SampleEntity
import com.pixelwebdev.pulse.data.db.SessionEntity
import com.pixelwebdev.pulse.domain.RrCodec
import com.pixelwebdev.pulse.domain.SessionAccumulator
import com.pixelwebdev.pulse.domain.ZoneMath
import kotlin.math.roundToInt
import kotlin.math.sin

class DemoSeeder(private val database: PulseDatabase) {
    suspend fun seed() {
        val dao = database.sessions()
        if (dao.demoCount() > 0) return
        val now = System.currentTimeMillis()
        insert(
            title = "Kettlebell complexes",
            startedAt = now - 3 * 60 * 60 * 1000L,
            durationMs = 18 * 60 * 1000L,
            stepMs = 2_000L,
            bpmAt = { elapsed -> kettlebell(elapsed) },
        )
        insert(
            title = "Weighted vest walk",
            startedAt = now - 26 * 60 * 60 * 1000L,
            durationMs = 32 * 60 * 1000L,
            stepMs = 2_000L,
            bpmAt = { elapsed -> vestWalk(elapsed) },
        )
    }

    private suspend fun insert(
        title: String,
        startedAt: Long,
        durationMs: Long,
        stepMs: Long,
        bpmAt: (Long) -> Int,
    ) {
        val maxHr = ZoneMath.maxHeartRate(ZoneMath.DEFAULT_AGE)
        val accumulator = SessionAccumulator(maxHr)
        val samples = mutableListOf<Pair<Long, Int>>()
        var elapsed = 0L
        while (elapsed <= durationMs) {
            val bpm = bpmAt(elapsed)
            val timestamp = startedAt + elapsed
            accumulator.onSample(timestamp, bpm, listOf(60_000.0 / bpm))
            samples += timestamp to bpm
            elapsed += stepMs
        }
        accumulator.pause(startedAt + durationMs)
        val summary = accumulator.snapshot(startedAt + durationMs)
        val dao = database.sessions()
        val id = database.withTransaction {
            val sessionId = dao.insertSession(
            SessionEntity(
                title = title,
                startedAt = startedAt,
                endedAt = startedAt + durationMs,
                updatedAt = startedAt + durationMs,
                elapsedMs = durationMs,
                age = ZoneMath.DEFAULT_AGE,
                maxHr = maxHr,
                avgBpm = summary.avgBpm,
                maxBpm = summary.maxBpm,
                minBpm = summary.minBpm,
                restMs = summary.zones.restMs,
                fatBurnMs = summary.zones.fatBurnMs,
                cardioMs = summary.zones.cardioMs,
                peakMs = summary.zones.peakMs,
                sampleCount = summary.sampleCount,
                source = "demo",
                deviceName = "Simulated strap",
                deviceAddress = null,
                state = "finished",
            ),
        )
            sessionId
        }
        database.withTransaction {
            dao.insertSamples(
                samples.map { (timestamp, bpm) ->
                    SampleEntity(
                        sessionId = id,
                        timestamp = timestamp,
                        bpm = bpm,
                        zone = ZoneMath.zoneFor(bpm, maxHr).name,
                        rr = RrCodec.encode(listOf(60_000.0 / bpm)),
                    )
                },
            )
        }
    }

    private fun kettlebell(elapsedMs: Long): Int {
        val second = elapsedMs / 1000.0
        val phase = second % 60.0
        val base = if (phase < 40.0) 122.0 + (phase / 40.0) * 40.0 else 162.0 - ((phase - 40.0) / 20.0) * 28.0
        return (base + sin(second / 7.0) * 3.0).roundToInt()
    }

    private fun vestWalk(elapsedMs: Long): Int {
        val second = elapsedMs / 1000.0
        val drift = sin(second / 180.0) * 8.0
        return (118.0 + drift + sin(second / 11.0) * 2.0).roundToInt()
    }
}
