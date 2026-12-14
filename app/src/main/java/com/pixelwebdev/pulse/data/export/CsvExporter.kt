package com.pixelwebdev.pulse.data.export

import android.content.Context
import androidx.core.content.FileProvider
import com.pixelwebdev.pulse.data.db.PulseDatabase
import com.pixelwebdev.pulse.domain.CsvFormatter
import com.pixelwebdev.pulse.domain.CsvSample
import com.pixelwebdev.pulse.domain.CsvWorkout
import com.pixelwebdev.pulse.domain.DailyLog
import com.pixelwebdev.pulse.domain.DayReading
import com.pixelwebdev.pulse.domain.HeartRateZone
import com.pixelwebdev.pulse.domain.RrCodec
import com.pixelwebdev.pulse.domain.ZoneMath
import com.pixelwebdev.pulse.domain.ZoneTimes
import java.time.LocalDate
import java.io.File

class CsvExporter(
    context: Context,
    private val database: PulseDatabase,
    /** Writes buffered samples to the database so an export does not miss the last seconds. */
    private val flush: suspend () -> Unit = {},
) {
    private val appContext = context.applicationContext

    suspend fun export(sessionId: Long): android.net.Uri? {
        flush()
        val session = database.sessions().get(sessionId) ?: return null
        val samples = database.sessions().samples(sessionId)
        val csv = CsvFormatter.format(
            CsvWorkout(
                athlete = "user",
                age = session.age,
                maxHeartRate = session.maxHr,
                title = session.title,
                startedAtMs = session.startedAt,
                elapsedMs = session.elapsedMs,
                avgBpm = session.avgBpm,
                maxBpm = session.maxBpm,
                minBpm = session.minBpm,
                zones = ZoneTimes(session.restMs, session.fatBurnMs, session.cardioMs, session.peakMs),
                deviceName = session.deviceName,
                source = session.source,
                samples = samples.map { sample ->
                    CsvSample(
                        timestampMs = sample.timestamp,
                        bpm = sample.bpm,
                        zone = HeartRateZone.valueOf(sample.zone),
                        rrIntervalsMs = RrCodec.decode(sample.rr),
                    )
                },
            ),
        )
        val dir = File(appContext.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "pulse-${session.id}.csv")
        file.writeText(csv)
        return FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
    }

    suspend fun exportDay(day: String, age: Int): android.net.Uri? {
        flush()
        val samples = database.daily().day(day)
        if (samples.isEmpty()) return null
        val maxHr = ZoneMath.maxHeartRate(age)
        val csv = DailyLog.formatDay(
            readings = samples.map { it.toReading() },
            day = LocalDate.parse(day),
            maxHr = maxHr,
            age = age,
        )
        return write("pulse-day-$day.csv", csv)
    }

    suspend fun exportAllDays(age: Int): android.net.Uri? {
        flush()
        val samples = database.daily().all()
        if (samples.isEmpty()) return null
        val maxHr = ZoneMath.maxHeartRate(age)
        val grouped = samples.map { it.toReading() to it.day }
            .groupBy { it.second }
            .mapKeys { LocalDate.parse(it.key) }
            .mapValues { (_, rows) -> rows.map { it.first } }
        val csv = DailyLog.formatAll(grouped, maxHr, age)
        return write("pulse-all-days.csv", csv)
    }

    private fun write(name: String, csv: String): android.net.Uri {
        val dir = File(appContext.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, name)
        file.writeText(csv)
        return FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
    }
}

private fun com.pixelwebdev.pulse.data.db.DailySampleEntity.toReading() = DayReading(
    timestampMs = timestamp,
    bpm = bpm,
    rrMs = RrCodec.decode(rr),
    inWorkout = sessionId != null,
)
