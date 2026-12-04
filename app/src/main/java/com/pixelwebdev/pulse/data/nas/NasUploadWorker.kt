package com.pixelwebdev.pulse.data.nas

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.pixelwebdev.pulse.PulseApp
import java.time.LocalDate

class NasUploadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = (applicationContext as PulseApp).graph
        return try {
            val prefs = graph.settings.current()
            if (!prefs.nasEnabled) return Result.success()
            graph.nasSync.sync(LocalDate.now())
            if (inputData.getBoolean(RESCHEDULE_MIDNIGHT, false)) {
                val latest = graph.settings.current()
                if (latest.nasEnabled && !latest.autoExport) graph.nasScheduler.scheduleMidnight()
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val RESCHEDULE_MIDNIGHT = "reschedule_midnight"
    }
}
