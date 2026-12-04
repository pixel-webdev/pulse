package com.pixelwebdev.pulse.data.export

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.pixelwebdev.pulse.PulseApp
import java.time.LocalDate

class DailyCsvExportWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = (applicationContext as PulseApp).graph
        return try {
            val prefs = graph.settings.current()
            if (!prefs.autoExport) return Result.success()
            graph.dailyExport.catchUp(LocalDate.now())
            if (graph.settings.current().autoExport) {
                graph.exportScheduler.scheduleNextMidnight()
            }
            if (graph.settings.current().nasEnabled) {
                try {
                    graph.nasSync.sync(LocalDate.now())
                } catch (_: Exception) {
                    graph.nasScheduler.enqueueNow()
                }
            }
            Result.success()
        } catch (_: Exception) {
            if (runAttemptCount >= MAX_ATTEMPTS - 1) Result.failure() else Result.retry()
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
    }
}
