package com.pixelwebdev.pulse

import com.pixelwebdev.pulse.domain.DailyLog
import com.pixelwebdev.pulse.domain.DayReading
import com.pixelwebdev.pulse.domain.HeartRateZone
import com.pixelwebdev.pulse.domain.ZoneMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class DailyLogTest {
    private val utc = ZoneOffset.UTC
    private val maxHr = ZoneMath.maxHeartRate(18)

    @Test
    fun groupsAcrossMidnight() {
        val midnight = LocalDate.of(2026, 12, 4).atStartOfDay().toInstant(utc).toEpochMilli()
        val readings = listOf(
            DayReading(midnight - 1_500L, 60),
            DayReading(midnight + 1_500L, 70),
        )
        val groups = DailyLog.groupByDay(readings, utc)
        assertEquals(setOf(LocalDate.of(2026, 12, 3), LocalDate.of(2026, 12, 4)), groups.keys)
        assertEquals(60, groups.getValue(LocalDate.of(2026, 12, 3)).single().bpm)
        assertEquals(70, groups.getValue(LocalDate.of(2026, 12, 4)).single().bpm)
    }

    @Test
    fun throttleKeepsOneRowPerSecond() {
        val readings = listOf(
            DayReading(1_000L, 70, listOf(800.0)),
            DayReading(1_400L, 80, listOf(750.0)),
            DayReading(1_900L, 90),
            DayReading(2_100L, 100),
        )
        val kept = DailyLog.throttleOnePerSecond(readings)
        assertEquals(listOf(70, 100), kept.map { it.bpm })
        assertEquals(1, kept.first().rrMs.size)
    }

    @Test
    fun statsUseGapCapZonesAndRestingWindow() {
        val start = 0L
        val readings = (0 until 90).map { second ->
            val bpm = if (second < 70) 60 else 140
            DayReading(start + second * 1_000L, bpm)
        }
        val stats = DailyLog.summarize(readings, maxHr)
        assertEquals(89_000L, stats.recordedMs)
        assertEquals(60, stats.minBpm)
        assertEquals(140, stats.maxBpm)
        assertEquals(78, stats.avgBpm)
        assertEquals(60, stats.restingBpm)
        assertTrue(stats.zones.restMs > stats.zones.fatBurnMs)
        assertEquals(HeartRateZone.REST, ZoneMath.zoneFor(60, maxHr))
        assertEquals(HeartRateZone.FAT_BURN, ZoneMath.zoneFor(140, maxHr))
    }

    @Test
    fun shortDayRestingIsTheLowestReading() {
        val readings = listOf(
            DayReading(0L, 90),
            DayReading(10_000L, 72),
            DayReading(20_000L, 88),
        )
        assertEquals(72, DailyLog.restingEstimate(readings))
    }

    @Test
    fun retentionDropsOldDaysAndForeverKeepsAll() {
        val today = LocalDate.of(2026, 12, 4)
        val days = listOf(
            today,
            today.minusDays(6),
            today.minusDays(7),
            today.minusDays(8),
        )
        assertEquals(
            setOf(today.minusDays(7), today.minusDays(8)),
            DailyLog.daysToDrop(days, today, keepDays = 7),
        )
        assertTrue(DailyLog.daysToDrop(days, today, keepDays = null).isEmpty())
        assertTrue(DailyLog.daysToDrop(days, today, keepDays = 0).isEmpty())
    }

    @Test
    fun dayCsvIncludesStatsAndWorkoutFlag() {
        val day = LocalDate.of(2026, 12, 4)
        val start = day.atStartOfDay().toInstant(utc).toEpochMilli()
        val csv = DailyLog.formatDay(
            readings = listOf(
                DayReading(start, 70, listOf(850.0), inWorkout = false),
                DayReading(start + 1_000L, 150, inWorkout = true),
            ),
            day = day,
            maxHr = maxHr,
            age = 18,
        )
        assertTrue(csv.contains("# day,\"2026-12-04\""))
        assertTrue(csv.contains("# age,\"18\""))
        assertTrue(csv.contains("# max_hr,\"202\""))
        assertTrue(csv.contains("day,elapsed_s,timestamp_utc,bpm,zone,rr_ms,in_workout"))
        assertTrue(csv.contains(",\"0\"\n"))
        assertTrue(csv.contains(",\"1\"\n"))
    }
}
