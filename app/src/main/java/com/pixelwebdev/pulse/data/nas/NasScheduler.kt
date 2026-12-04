package com.pixelwebdev.pulse.data.nas

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.pixelwebdev.pulse.data.settings.SettingsStore
import com.pixelwebdev.pulse.domain.LogExport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Hourly unmetered upload, plus a one-time run when Wi-Fi returns.
 * When the daily CSV export is off, a separate midnight job still runs.
 * When that export is on, the upload is started after it instead.
 * No exact alarms and no wake lock beyond WorkManager's own job.
 */
class NasScheduler(
    context: Context,
    private val settings: SettingsStore,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun ensureScheduled() {
        scope.launch { apply() }
    }

    fun enqueueNow() {
        val request = OneTimeWorkRequestBuilder<NasUploadWorker>()
            .setConstraints(unmetered())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            IMMEDIATE,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    fun scheduleMidnight() {
        val request = OneTimeWorkRequestBuilder<NasUploadWorker>()
            .setInputData(workDataOf(NasUploadWorker.RESCHEDULE_MIDNIGHT to true))
            .setInitialDelay(LogExport.millisUntilNextMidnight(ZonedDateTime.now()), TimeUnit.MILLISECONDS)
            .setConstraints(unmetered())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            MIDNIGHT,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancel() {
        val wm = WorkManager.getInstance(appContext)
        wm.cancelUniqueWork(HOURLY)
        wm.cancelUniqueWork(IMMEDIATE)
        wm.cancelUniqueWork(MIDNIGHT)
    }

    private suspend fun apply() {
        val prefs = settings.current()
        val wm = WorkManager.getInstance(appContext)
        if (!prefs.nasEnabled) {
            cancel()
            return
        }
        val hourly = PeriodicWorkRequestBuilder<NasUploadWorker>(1, TimeUnit.HOURS)
            .setConstraints(unmetered())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        wm.enqueueUniquePeriodicWork(HOURLY, ExistingPeriodicWorkPolicy.KEEP, hourly)
        enqueueNow()
        if (prefs.autoExport) wm.cancelUniqueWork(MIDNIGHT) else scheduleMidnight()
    }

    private fun unmetered(): Constraints =
        Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()

    companion object {
        const val HOURLY = "pulse-nas-hourly"
        const val IMMEDIATE = "pulse-nas-now"
        const val MIDNIGHT = "pulse-nas-midnight"
    }
}
