package com.pixelwebdev.pulse.data.drive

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
import com.pixelwebdev.pulse.domain.DriveUpload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Uploads on Wi-Fi only (unmetered networks). WorkManager holds the job until
 * unmetered Wi-Fi is available, then retries with backoff. The open day is not posted
 * again on every flush: the worker skips it for 15 minutes unless forced.
 */
class DriveScheduler(
    context: Context,
    private val settings: SettingsStore,
    private val tokens: DriveCredentialStore,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastFlushEnqueueMs = 0L

    fun ensureScheduled() {
        scope.launch { apply() }
    }

    fun enqueueNow(force: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<DriveUploadWorker>()
            .setInputData(workDataOf(DriveUploadWorker.FORCE to force))
            .setConstraints(unmetered())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            IMMEDIATE,
            if (force) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
    }

    /** Called after a batch of samples is written. Does not upload when Drive is off. */
    fun onSamplesFlushed() {
        val now = System.currentTimeMillis()
        if (now - lastFlushEnqueueMs < FLUSH_ENQUEUE_GAP_MS) return
        lastFlushEnqueueMs = now
        scope.launch {
            val prefs = settings.current()
            if (!ready(prefs.driveEnabled, prefs.driveUrl)) return@launch
            enqueueNow(force = false)
        }
    }

    fun onRecordingStopped() {
        scope.launch {
            val prefs = settings.current()
            if (!ready(prefs.driveEnabled, prefs.driveUrl)) return@launch
            enqueueNow(force = true)
        }
    }

    fun cancel() {
        val wm = WorkManager.getInstance(appContext)
        wm.cancelUniqueWork(HOURLY)
        wm.cancelUniqueWork(IMMEDIATE)
    }

    private suspend fun apply() {
        val prefs = settings.current()
        val wm = WorkManager.getInstance(appContext)
        if (!ready(prefs.driveEnabled, prefs.driveUrl)) {
            cancel()
            if (prefs.driveEnabled && prefs.driveLastStatus.isBlank()) {
                settings.setDriveStatus(0L, "Add the web app URL and token")
            }
            return
        }
        val hourly = PeriodicWorkRequestBuilder<DriveUploadWorker>(1, TimeUnit.HOURS)
            .setConstraints(unmetered())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        wm.enqueueUniquePeriodicWork(HOURLY, ExistingPeriodicWorkPolicy.UPDATE, hourly)
        enqueueNow(force = false)
    }

    private fun ready(enabled: Boolean, url: String): Boolean =
        enabled && url.isNotBlank() && tokens.hasToken() && DriveUpload.urlError(url) == null

    private fun unmetered(): Constraints =
        Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()

    companion object {
        const val HOURLY = "pulse-drive-hourly"
        const val IMMEDIATE = "pulse-drive-now"
        private const val FLUSH_ENQUEUE_GAP_MS = 60_000L
    }
}
