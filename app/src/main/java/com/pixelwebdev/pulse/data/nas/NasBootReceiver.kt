package com.pixelwebdev.pulse.data.nas

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.pixelwebdev.pulse.PulseApp

/** WorkManager already persists jobs. This puts them back if a reboot cleared a pending run. */
class NasBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val graph = (context.applicationContext as PulseApp).graph
        graph.exportScheduler.ensureScheduled()
        graph.nasScheduler.ensureScheduled()
    }
}
