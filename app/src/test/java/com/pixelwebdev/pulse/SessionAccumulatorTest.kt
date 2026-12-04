package com.pixelwebdev.pulse

import com.pixelwebdev.pulse.domain.ActiveTimer
import com.pixelwebdev.pulse.domain.CsvFormatter
import com.pixelwebdev.pulse.domain.CsvSample
import com.pixelwebdev.pulse.domain.CsvWorkout
import com.pixelwebdev.pulse.domain.HeartRateZone
import com.pixelwebdev.pulse.domain.RrCodec
import com.pixelwebdev.pulse.domain.SessionAccumulator
import com.pixelwebdev.pulse.domain.ZoneTimes
import com.pixelwebdev.pulse.domain.formatElapsed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionAccumulatorTest {
    private val maxHr = 200

    @Test
    fun timeInZoneAndSampleAverage() {
        val stats = SessionAccumulator(maxHr)
        stats.onSample(0, 100) // 50% rest
        stats.onSample(2_000, 180) // 90% peak
        val summary = stats.snapshot(4_000)

        assertEquals(2_000L, summary.zones.restMs)
        assertEquals(2_000L, summary.zones.peakMs)
        assertEquals(0L, summary.zones.fatBurnMs)
        assertEquals(0L, summary.zones.cardioMs)
        assertEquals(4_000L, summary.zoneDurationMs)
        assertEquals(140, summary.avgBpm)
        assertEquals(100, summary.minBpm)
        assertEquals(180, summary.maxBpm)
        assertEquals(2, summary.sampleCount)
    }

    @Test
    fun pauseDoesNotCountTheGap() {
        val stats = SessionAccumulator(maxHr)
        stats.onSample(0, 100)
        stats.pause(2_000)
        stats.onSample(20_000, 160) // 80% cardio
        val summary = stats.snapshot(22_000)

        assertEquals(2_000L, summary.zones.restMs)
        assertEquals(2_000L, summary.zones.cardioMs)
        assertEquals(4_000L, summary.zoneDurationMs)
        assertEquals(130, summary.avgBpm)
        assertEquals(100, summary.minBpm)
        assertEquals(160, summary.maxBpm)
    }

    @Test
    fun longGapIsCapped() {
        val stats = SessionAccumulator(maxHr)
        stats.onSample(0, 100)
        stats.onSample(10_000, 100)
        val summary = stats.snapshot(10_000)
        assertEquals(SessionAccumulator.MAX_GAP_MS, summary.zones.restMs)
        assertEquals(100, summary.avgBpm)
    }

    @Test
    fun rrIntervalsAreAveraged() {
        val stats = SessionAccumulator(maxHr)
        stats.onSample(0, 120, listOf(500.0, 510.0))
        stats.onSample(1_000, 120, listOf(490.0))
        val summary = stats.snapshot(1_000)
        assertEquals(3, summary.rrCount)
        assertEquals(500.0, summary.avgRrMs!!, 0.001)
    }

    @Test
    fun emptySnapshot() {
        val summary = SessionAccumulator(maxHr).snapshot(0)
        assertEquals(0, summary.avgBpm)
        assertEquals(0, summary.minBpm)
        assertEquals(0, summary.maxBpm)
        assertEquals(0, summary.sampleCount)
        assertNull(summary.avgRrMs)
        assertEquals(0L, summary.zoneDurationMs)
    }

    @Test
    fun averageRoundsHalfAwayFromZero() {
        val stats = SessionAccumulator(maxHr)
        stats.onSample(0, 100)
        stats.onSample(1_000, 101)
        assertEquals(101, stats.snapshot(1_000).avgBpm)
    }

    @Test
    fun zonesAccumulateAtDefaultMax() {
        val stats = SessionAccumulator(ZoneMathAge.max)
        // At max 202: 100 is rest, 160 is cardio, 180 is peak.
        stats.onSample(0, 100)
        stats.onSample(2_000, 160)
        stats.onSample(3_500, 180)
        val summary = stats.snapshot(5_000)
        assertEquals(2_000L, summary.zones.restMs)
        assertEquals(1_500L, summary.zones.cardioMs)
        assertEquals(1_500L, summary.zones.peakMs)
    }

    @Test
    fun activeTimerExcludesPause() {
        val timer = ActiveTimer()
        timer.start(1_000)
        assertEquals(4_000L, timer.elapsedMs(5_000))
        timer.pause(5_000)
        assertEquals(4_000L, timer.elapsedMs(9_000))
        timer.resume(9_000)
        assertEquals(6_500L, timer.elapsedMs(11_500))
    }

    @Test
    fun elapsedFormatting() {
        assertEquals("00:00", formatElapsed(0))
        assertEquals("03:05", formatElapsed(185_000))
        assertEquals("1:01:01", formatElapsed(3_661_000))
    }

    @Test
    fun rrCodecRoundTrip() {
        assertEquals("781.3,500.0", RrCodec.encode(listOf(781.25, 500.0)))
        assertEquals(listOf(781.3, 500.0), RrCodec.decode("781.3,500.0"))
        assertTrue(RrCodec.decode("").isEmpty())
    }

    @Test
    fun csvContainsHeaderAndSampleRow() {
        val csv = CsvFormatter.format(
            CsvWorkout(
                athlete = "user",
                age = 18,
                maxHeartRate = 202,
                title = "Kettlebell",
                startedAtMs = 1_700_000_000_000,
                elapsedMs = 65_000,
                avgBpm = 142,
                maxBpm = 160,
                minBpm = 110,
                zones = ZoneTimes(restMs = 10_000, fatBurnMs = 20_000, cardioMs = 30_000, peakMs = 5_000),
                deviceName = "Polar H10",
                source = "ble",
                samples = listOf(
                    CsvSample(
                        timestampMs = 1_700_000_005_000,
                        bpm = 142,
                        zone = HeartRateZone.CARDIO,
                        rrIntervalsMs = listOf(422.5),
                    ),
                ),
            ),
        )
        assertTrue(csv.contains("# athlete,\"user\""))
        assertTrue(csv.contains("# age,\"18\""))
        assertTrue(csv.contains("# max_hr,\"202\""))
        assertTrue(csv.contains("elapsed_s,timestamp_utc,bpm,zone,rr_ms"))
        assertTrue(csv.contains(",\"142\",\"CARDIO\",\"422.5\""))
        assertTrue(csv.contains("2023-11-14T22:13:20Z") || csv.contains("2023-11-14T22:13:25Z"))
    }
}

private object ZoneMathAge {
    val max = com.pixelwebdev.pulse.domain.ZoneMath.maxHeartRate(18)
}
