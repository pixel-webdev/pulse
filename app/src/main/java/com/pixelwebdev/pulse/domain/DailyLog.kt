package com.pixelwebdev.pulse.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

data class DayReading(
    val timestampMs: Long,
    val bpm: Int,
    val rrMs: List<Double> = emptyList(),
    val inWorkout: Boolean = false,
)

data class DayStats(
    val recordedMs: Long,
    val minBpm: Int,
    val avgBpm: Int,
    val maxBpm: Int,
    val restingBpm: Int,
    val zones: ZoneTimes,
    val sampleCount: Int,
)

object DailyLog {
    const val MAX_GAP_MS = 2_500L
    private const val RESTING_WINDOW_MS = 60_000L

    fun localDate(timestampMs: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(timestampMs).atZone(zone).toLocalDate()

    fun groupByDay(readings: List<DayReading>, zone: ZoneId): Map<LocalDate, List<DayReading>> =
        readings.groupBy { localDate(it.timestampMs, zone) }

    /**
     * At most one row per clock second. The first reading in each second wins so
     * a later duplicate from a reconnect does not create another row.
     */
    fun throttleOnePerSecond(readings: List<DayReading>): List<DayReading> {
        val kept = LinkedHashMap<Long, DayReading>()
        readings.sortedBy { it.timestampMs }.forEach { reading ->
            val second = reading.timestampMs / 1000L
            if (!kept.containsKey(second)) kept[second] = reading
        }
        return kept.values.toList()
    }

    fun summarize(readings: List<DayReading>, maxHr: Int): DayStats {
        if (readings.isEmpty()) {
            return DayStats(0L, 0, 0, 0, 0, ZoneTimes(), 0)
        }
        val sorted = readings.sortedBy { it.timestampMs }
        var zones = ZoneTimes()
        var recorded = 0L
        for (index in 0 until sorted.lastIndex) {
            val gap = (sorted[index + 1].timestampMs - sorted[index].timestampMs).coerceAtLeast(0L)
            val dt = gap.coerceAtMost(MAX_GAP_MS)
            recorded += dt
            val zone = ZoneMath.zoneFor(sorted[index].bpm, maxHr)
            zones = zones.plus(zone, dt)
        }
        val bpms = sorted.map { it.bpm }
        val avg = bpms.average().roundToInt()
        return DayStats(
            recordedMs = recorded,
            minBpm = bpms.min(),
            avgBpm = avg,
            maxBpm = bpms.max(),
            restingBpm = restingEstimate(sorted),
            zones = zones,
            sampleCount = sorted.size,
        )
    }

    /**
     * Lowest average heart rate across any span of at least 60 seconds.
     * Shorter days use the lowest single reading.
     */
    fun restingEstimate(readings: List<DayReading>): Int {
        if (readings.isEmpty()) return 0
        val sorted = readings.sortedBy { it.timestampMs }
        if (sorted.last().timestampMs - sorted.first().timestampMs < RESTING_WINDOW_MS) {
            return sorted.minOf { it.bpm }
        }
        var start = 0
        var sum = 0L
        var best = Int.MAX_VALUE
        var found = false
        for (end in sorted.indices) {
            sum += sorted[end].bpm
            while (sorted[end].timestampMs - sorted[start].timestampMs > RESTING_WINDOW_MS) {
                sum -= sorted[start].bpm
                start += 1
            }
            val span = sorted[end].timestampMs - sorted[start].timestampMs
            val count = end - start + 1
            if (span >= RESTING_WINDOW_MS && count > 0) {
                val avg = (sum.toDouble() / count).roundToInt()
                if (avg < best) best = avg
                found = true
            }
        }
        return if (found) best else sorted.minOf { it.bpm }
    }

    /**
     * Days strictly older than [keepDays] before [today] are dropped.
     * A null or non-positive [keepDays] keeps everything.
     */
    fun daysToDrop(days: Collection<LocalDate>, today: LocalDate, keepDays: Int?): Set<LocalDate> {
        if (keepDays == null || keepDays <= 0) return emptySet()
        return days.filter { day ->
            java.time.temporal.ChronoUnit.DAYS.between(day, today) >= keepDays
        }.toSet()
    }

    fun formatDay(readings: List<DayReading>, day: LocalDate, maxHr: Int, age: Int): String {
        val stats = summarize(readings, maxHr)
        return buildCsv(
            day = day.toString(),
            age = age,
            maxHr = maxHr,
            stats = stats,
            readings = readings.sortedBy { it.timestampMs },
            dayStartMs = readings.minOfOrNull { it.timestampMs } ?: 0L,
        )
    }

    fun formatAll(days: Map<LocalDate, List<DayReading>>, maxHr: Int, age: Int): String {
        val builder = StringBuilder()
        builder.append("# kind,all_days\n")
        builder.append("# age,").append(age).append('\n')
        builder.append("# max_hr,").append(maxHr).append('\n')
        builder.append("day,elapsed_s,timestamp_utc,bpm,zone,rr_ms,in_workout\n")
        days.toSortedMap().forEach { (day, readings) ->
            val start = readings.minOf { it.timestampMs }
            readings.sortedBy { it.timestampMs }.forEach { reading ->
                appendRow(builder, day.toString(), reading, start, maxHr)
            }
        }
        return builder.toString()
    }

    private fun buildCsv(
        day: String,
        age: Int,
        maxHr: Int,
        stats: DayStats,
        readings: List<DayReading>,
        dayStartMs: Long,
    ): String {
        val builder = StringBuilder()
        fun meta(key: String, value: String) {
            builder.append("# ").append(key).append(',').append(CsvSafety.field(value)).append('\n')
        }
        meta("kind", "day")
        meta("day", day)
        meta("age", age.toString())
        meta("max_hr", maxHr.toString())
        meta("recorded_s", "%.1f".format(Locale.US, stats.recordedMs / 1000.0))
        meta("avg_bpm", stats.avgBpm.toString())
        meta("max_bpm", stats.maxBpm.toString())
        meta("min_bpm", stats.minBpm.toString())
        meta("resting_bpm", stats.restingBpm.toString())
        meta("rest_s", "%.1f".format(Locale.US, stats.zones.restMs / 1000.0))
        meta("fat_burn_s", "%.1f".format(Locale.US, stats.zones.fatBurnMs / 1000.0))
        meta("cardio_s", "%.1f".format(Locale.US, stats.zones.cardioMs / 1000.0))
        meta("peak_s", "%.1f".format(Locale.US, stats.zones.peakMs / 1000.0))
        builder.append("day,elapsed_s,timestamp_utc,bpm,zone,rr_ms,in_workout\n")
        readings.forEach { appendRow(builder, day, it, dayStartMs, maxHr) }
        return builder.toString()
    }

    private val iso: DateTimeFormatter =
        DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneOffset.UTC)

    private fun appendRow(
        builder: StringBuilder,
        day: String,
        reading: DayReading,
        startMs: Long,
        maxHr: Int,
    ) {
        val elapsed = (reading.timestampMs - startMs) / 1000.0
        val rr = reading.rrMs.joinToString(" ") { "%.1f".format(Locale.US, it) }
        builder.append(CsvSafety.field(day)).append(',')
        builder.append(CsvSafety.field("%.1f".format(Locale.US, elapsed))).append(',')
        builder.append(CsvSafety.field(iso.format(Instant.ofEpochMilli(reading.timestampMs)))).append(',')
        builder.append(CsvSafety.field(reading.bpm.toString())).append(',')
        builder.append(CsvSafety.field(ZoneMath.zoneFor(reading.bpm, maxHr).name)).append(',')
        builder.append(CsvSafety.field(rr)).append(',')
        builder.append(CsvSafety.field(if (reading.inWorkout) "1" else "0")).append('\n')
    }
}
