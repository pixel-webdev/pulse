package com.pixelwebdev.pulse

import android.content.Context
import com.pixelwebdev.pulse.data.daily.DailyLogger
import com.pixelwebdev.pulse.data.db.PulseDatabase
import com.pixelwebdev.pulse.data.demo.DemoSeeder
import com.pixelwebdev.pulse.data.export.CsvExporter
import com.pixelwebdev.pulse.data.export.DailyCsvExport
import com.pixelwebdev.pulse.data.export.DailyExportScheduler
import com.pixelwebdev.pulse.data.export.LogFileWriter
import com.pixelwebdev.pulse.data.nas.HomeWifiProbe
import com.pixelwebdev.pulse.data.nas.NasCredentialStore
import com.pixelwebdev.pulse.data.nas.NasScheduler
import com.pixelwebdev.pulse.data.nas.NasSync
import com.pixelwebdev.pulse.data.nas.NasWifiWatcher
import com.pixelwebdev.pulse.data.monitor.HeartRateMonitor
import com.pixelwebdev.pulse.data.settings.SettingsStore
import com.pixelwebdev.pulse.data.workout.WorkoutRecorder

class AppGraph(context: Context) {
    val appContext: Context = context.applicationContext
    val settings = SettingsStore(appContext)
    val database: PulseDatabase = PulseDatabase.create(appContext)
    val monitor = HeartRateMonitor(appContext, settings)
    val recorder = WorkoutRecorder(database, monitor, settings)
    val dailyLogger = DailyLogger(appContext, database, monitor, settings, recorder)
    val seeder = DemoSeeder(database)
    val exporter = CsvExporter(appContext, database)
    val logFiles = LogFileWriter(appContext)
    val dailyExport = DailyCsvExport(appContext, database, settings, logFiles)
    val exportScheduler = DailyExportScheduler(appContext, settings)
    val nasCredentials = NasCredentialStore(appContext)
    val homeWifi = HomeWifiProbe(appContext, settings)
    val nasSync = NasSync(database, settings, nasCredentials, dailyExport, homeWifi)
    val nasScheduler = NasScheduler(appContext, settings)
    val nasWifi = NasWifiWatcher(appContext, settings, nasScheduler)
}
