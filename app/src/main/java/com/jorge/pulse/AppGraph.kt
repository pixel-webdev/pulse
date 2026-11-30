package com.jorge.pulse

import android.content.Context
import com.jorge.pulse.data.db.PulseDatabase
import com.jorge.pulse.data.demo.DemoSeeder
import com.jorge.pulse.data.export.CsvExporter
import com.jorge.pulse.data.monitor.HeartRateMonitor
import com.jorge.pulse.data.settings.SettingsStore
import com.jorge.pulse.data.workout.WorkoutRecorder

class AppGraph(context: Context) {
    val appContext: Context = context.applicationContext
    val settings = SettingsStore(appContext)
    val database: PulseDatabase = PulseDatabase.create(appContext)
    val monitor = HeartRateMonitor(appContext, settings)
    val recorder = WorkoutRecorder(database, monitor, settings)
    val seeder = DemoSeeder(database)
    val exporter = CsvExporter(appContext, database)
}
