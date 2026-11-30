package com.pixelwebdev.pulse.data.export

import android.content.Context
import androidx.core.content.FileProvider
import com.pixelwebdev.pulse.data.db.PulseDatabase
import com.pixelwebdev.pulse.domain.CsvFormatter
import com.pixelwebdev.pulse.domain.CsvSample
import com.pixelwebdev.pulse.domain.CsvWorkout
import com.pixelwebdev.pulse.domain.HeartRateZone
import com.pixelwebdev.pulse.domain.RrCodec
import com.pixelwebdev.pulse.domain.ZoneTimes
import java.io.File

class CsvExporter(
    context: Context,
    private val database: PulseDatabase,
) {
    private val appContext = context.applicationContext

    suspend fun export(sessionId: Long): android.net.Uri? {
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
}
