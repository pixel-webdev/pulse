package com.pixelwebdev.pulse.data.export

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.pixelwebdev.pulse.data.settings.SettingsStore
import com.pixelwebdev.pulse.domain.LogExport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * One inexact WorkManager job, rescheduled for the next local midnight
 * after it runs. No AlarmManager and no wake lock. If the phone is off
 * at midnight, WorkManager runs the job when the device is next awake
 * and [com.pixelwebdev.pulse.domain.LogExport.daysToCatchUp] fills the gap.
 */
class DailyExportScheduler(
    context: Context,
    private val settings: SettingsStore,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun ensureScheduled() {
        scope.launch {
            val wm = WorkManager.getInstance(appContext)
            val prefs = settings.current()
            if (!prefs.autoExport) {
                wm.cancelUniqueWork(UNIQUE)
                return@launch
            }
            val pending = wm.getWorkInfosForUniqueWork(UNIQUE).get().any { info ->
                info.state == WorkInfo.State.ENQUEUED || info.state == WorkInfo.State.RUNNING
            }
            if (!pending) enqueue(0L)
        }
    }

    fun scheduleNextMidnight() {
        enqueue(LogExport.millisUntilNextMidnight(ZonedDateTime.now()))
    }

    fun cancel() {
        WorkManager.getInstance(appContext).cancelUniqueWork(UNIQUE)
    }

    private fun enqueue(delayMs: Long) {
        val request = OneTimeWorkRequestBuilder<DailyCsvExportWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            UNIQUE,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    companion object {
        const val UNIQUE = "pulse-daily-csv"
    }
}
