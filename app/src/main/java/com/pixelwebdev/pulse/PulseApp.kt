package com.pixelwebdev.pulse

import android.app.Application

class PulseApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.monitor.start()
        graph.recorder.start()
        graph.dailyLogger.start()
        graph.exportScheduler.ensureScheduled()
        graph.nasScheduler.ensureScheduled()
        graph.nasWifi.start()
    }
}
