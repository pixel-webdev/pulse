package com.pixelwebdev.pulse.data.export

import android.net.Uri
import androidx.core.content.FileProvider
import com.pixelwebdev.pulse.data.db.PulseDatabase
import com.pixelwebdev.pulse.data.settings.SettingsStore
import com.pixelwebdev.pulse.domain.DailyLog
import com.pixelwebdev.pulse.domain.DayReading
import com.pixelwebdev.pulse.domain.LogExport
import com.pixelwebdev.pulse.domain.RrCodec
import com.pixelwebdev.pulse.domain.ZoneMath
import java.time.LocalDate

/**
 * Builds a day's CSV from Room and writes it where Settings says.
 * Catch-up exports only completed days and remembers the last one written
 * so a later run continues instead of skipping a day that never landed.
 */
class DailyCsvExport(
    private val context: android.content.Context,
    private val database: PulseDatabase,
    private val settings: SettingsStore,
    private val writer: LogFileWriter,
) {
    private val appContext = context.applicationContext

    suspend fun renderDay(day: LocalDate, age: Int): String {
        val samples = database.daily().day(day.toString())
        val readings = samples.map { row ->
            DayReading(
                timestampMs = row.timestamp,
                bpm = row.bpm,
                rrMs = RrCodec.decode(row.rr),
                inWorkout = row.sessionId != null,
            )
        }
        return DailyLog.formatDay(readings, day, ZoneMath.maxHeartRate(age), age)
    }

    /** Midnight path. Does not include today. */
    suspend fun catchUp(today: LocalDate) {
        val prefs = settings.current()
        if (!prefs.autoExport) return
        val last = prefs.lastAutoExport?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val withData = database.daily().days().mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }
        val due = LogExport.daysToCatchUp(today, withData, last)
        var destination = prefs.logDestination
        var treeUri = prefs.treeUri
        for (day in due) {
            val csv = renderDay(day, prefs.age)
            val result = writer.write(LogExport.fileName(day), csv, destination, treeUri)
            if (result.permissionLost) {
                settings.fallBackToAppStorage()
                destination = com.pixelwebdev.pulse.domain.LogDestination.APP
                treeUri = null
            }
            settings.setLastAutoExport(day)
        }
    }

    /** Today's file, then a FileProvider URI for the share sheet. */
    suspend fun exportToday(): Uri {
        val prefs = settings.current()
        val today = LocalDate.now()
        val csv = renderDay(today, prefs.age)
        val result = writer.write(LogExport.fileName(today), csv, prefs.logDestination, prefs.treeUri)
        if (result.permissionLost) settings.fallBackToAppStorage()
        return FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            result.shareFile,
        )
    }
}
