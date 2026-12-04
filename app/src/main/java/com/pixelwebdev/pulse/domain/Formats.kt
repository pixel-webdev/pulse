package com.pixelwebdev.pulse.domain

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

fun formatElapsed(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

object RrCodec {
    fun encode(values: List<Double>): String =
        values.joinToString(",") { value ->
            ((value * 10.0).roundToInt() / 10.0).toString()
        }

    fun decode(text: String): List<Double> {
        if (text.isBlank()) return emptyList()
        return text.split(',').mapNotNull { token -> token.toDoubleOrNull() }
    }
}

data class CsvSample(
    val timestampMs: Long,
    val bpm: Int,
    val zone: HeartRateZone,
    val rrIntervalsMs: List<Double>,
)

data class CsvWorkout(
    val athlete: String,
    val age: Int,
    val maxHeartRate: Int,
    val title: String,
    val startedAtMs: Long,
    val elapsedMs: Long,
    val avgBpm: Int,
    val maxBpm: Int,
    val minBpm: Int,
    val zones: ZoneTimes,
    val deviceName: String?,
    val source: String,
    val samples: List<CsvSample>,
)

object CsvFormatter {
    private val iso: DateTimeFormatter =
        DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneOffset.UTC)

    fun format(workout: CsvWorkout): String {
        val builder = StringBuilder()
        fun meta(key: String, value: String) {
            builder.append("# ").append(key).append(',').append(CsvSafety.field(value)).append('\n')
        }
        meta("athlete", workout.athlete)
        meta("age", workout.age.toString())
        meta("max_hr", workout.maxHeartRate.toString())
        meta("title", workout.title)
        meta("started_utc", iso.format(Instant.ofEpochMilli(workout.startedAtMs)))
        meta("elapsed_s", "%.1f".format(Locale.US, workout.elapsedMs / 1000.0))
        meta("avg_bpm", workout.avgBpm.toString())
        meta("max_bpm", workout.maxBpm.toString())
        meta("min_bpm", workout.minBpm.toString())
        meta("rest_s", "%.1f".format(Locale.US, workout.zones.restMs / 1000.0))
        meta("fat_burn_s", "%.1f".format(Locale.US, workout.zones.fatBurnMs / 1000.0))
        meta("cardio_s", "%.1f".format(Locale.US, workout.zones.cardioMs / 1000.0))
        meta("peak_s", "%.1f".format(Locale.US, workout.zones.peakMs / 1000.0))
        meta("device", workout.deviceName ?: "")
        meta("source", workout.source)
        builder.append("elapsed_s,timestamp_utc,bpm,zone,rr_ms\n")
        workout.samples.forEach { sample ->
            val elapsed = (sample.timestampMs - workout.startedAtMs) / 1000.0
            val rr = sample.rrIntervalsMs.joinToString(" ") { value ->
                "%.1f".format(Locale.US, value)
            }
            builder.append(CsvSafety.field("%.1f".format(Locale.US, elapsed)))
            builder.append(',')
            builder.append(CsvSafety.field(iso.format(Instant.ofEpochMilli(sample.timestampMs))))
            builder.append(',')
            builder.append(CsvSafety.field(sample.bpm.toString()))
            builder.append(',')
            builder.append(CsvSafety.field(sample.zone.name))
            builder.append(',')
            builder.append(CsvSafety.field(rr))
            builder.append('\n')
        }
        return builder.toString()
    }
}
