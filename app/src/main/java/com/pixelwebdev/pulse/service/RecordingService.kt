package com.pixelwebdev.pulse.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.pixelwebdev.pulse.MainActivity
import com.pixelwebdev.pulse.PulseApp
import com.pixelwebdev.pulse.R
import com.pixelwebdev.pulse.data.ble.BlePermissions
import com.pixelwebdev.pulse.data.workout.WorkoutPhase
import com.pixelwebdev.pulse.domain.formatElapsed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class RecordingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null
    private var lastNotifiedAt = 0L
    private var lastNotifiedBpm: Int? = null
    private var lastNotifiedKey: String? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    graph().monitor.setScreenOn(false)
                    flushBuffers()
                }
                Intent.ACTION_SCREEN_ON -> graph().monitor.setScreenOn(true)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        running = true
        graph().recorder.serviceRunning = true
        createChannel()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, filter)
        }
        val interactive = getSystemService(PowerManager::class.java)?.isInteractive != false
        graph().monitor.setScreenOn(interactive)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_LOG_STOP) {
            logging = false
            scope.launch {
                graph().dailyLogger.stopFromUser()
                if (graph().recorder.workout.value == null) {
                    ServiceCompat.stopForeground(this@RecordingService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    refreshNotification()
                }
            }
            return START_STICKY
        }
        if (action == ACTION_STOP) {
            scope.launch {
                graph().recorder.stop()
                if (graph().dailyLogger.active) {
                    refreshNotification()
                } else {
                    ServiceCompat.stopForeground(this@RecordingService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
            return if (graph().dailyLogger.active) START_STICKY else START_NOT_STICKY
        }
        if (action == ACTION_LOG_END) {
            logging = false
            if (graph().recorder.workout.value == null) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            refreshNotification()
            return START_STICKY
        }
        if (action == ACTION_LOG) {
            logging = true
            promoteToForeground()
            scope.launch {
                graph().monitor.ensureConnection()
                refreshNotification()
            }
            observe()
            return START_STICKY
        }
        promoteToForeground()
        scope.launch {
            val recorder = graph().recorder
            when (action) {
                ACTION_PAUSE -> recorder.pause()
                ACTION_RESUME -> recorder.resume()
                else -> {
                    graph().monitor.ensureConnection()
                    val allDayRestart = action == null && graph().settings.current().allDay
                    val openWorkout = graph().database.sessions().openSession()
                    if (allDayRestart && openWorkout == null) {
                        logging = true
                        graph().dailyLogger.allowRecording()
                    } else {
                        recorder.startOrContinue()
                    }
                }
            }
            refreshNotification()
        }
        observe()
        return START_STICKY
    }

    /** The user swiped the app away. Write what is buffered before the process can be reclaimed. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        flushBuffers()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        flushBuffers()
        observeJob?.cancel()
        runCatching { unregisterReceiver(screenReceiver) }
        graph().monitor.setScreenOn(true)
        graph().recorder.serviceRunning = false
        running = false
        logging = false
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Runs on the graph's own scopes, so it still finishes after this service's scope is cancelled. */
    private fun flushBuffers() {
        graph().recorder.flushAsync()
        graph().dailyLogger.flushAsync()
    }

    private fun observe() {
        if (observeJob?.isActive == true) return
        observeJob = scope.launch {
            combine(graph().recorder.workout, graph().monitor.state) { workout, monitor ->
                workout to monitor
            }.collect { (workout, monitor) ->
                val bpm = monitor.reading?.bpm
                val key = "${workout?.phase}:${monitor.connection}:${graph().dailyLogger.active}"
                val now = System.currentTimeMillis()
                val bpmJump = bpm != null && lastNotifiedBpm != null && kotlin.math.abs(bpm - lastNotifiedBpm!!) >= BPM_STEP
                val stateChanged = key != lastNotifiedKey
                if (stateChanged || bpmJump || now - lastNotifiedAt >= NOTIFY_INTERVAL_MS) {
                    lastNotifiedKey = key
                    lastNotifiedBpm = bpm
                    refreshNotification()
                }
            }
        }
    }

    private fun promoteToForeground() {
        val notification = buildNotification(placeholder = true)
        val type = foregroundType()
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun refreshNotification() {
        lastNotifiedAt = System.currentTimeMillis()
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(placeholder = false))
    }

    private fun buildNotification(placeholder: Boolean): Notification {
        val workout = graph().recorder.workout.value
        val loggingOnly = workout == null && graph().dailyLogger.active
        val bpm = graph().monitor.state.value.reading?.bpm
        if (loggingOnly) {
            return loggingNotification(bpm)
        }
        val text = when {
            placeholder && workout == null -> "Starting workout"
            workout == null -> "Workout ended"
            workout.phase == WorkoutPhase.Paused -> "Paused · ${formatElapsed(workout.elapsedMs)}"
            bpm != null -> "$bpm bpm · ${formatElapsed(workout.elapsedMs)}"
            else -> "Recording · ${formatElapsed(workout.elapsedMs)}"
        }
        val title = workout?.title ?: getString(R.string.notification_title)
        val pauseAction = if (workout?.phase == WorkoutPhase.Paused) {
            NotificationCompat.Action.Builder(
                R.drawable.ic_stat_heart,
                getString(R.string.action_resume),
                servicePending(ACTION_RESUME),
            ).build()
        } else {
            NotificationCompat.Action.Builder(
                R.drawable.ic_stat_heart,
                getString(R.string.action_pause),
                servicePending(ACTION_PAUSE),
            ).build()
        }
        val stopAction = NotificationCompat.Action.Builder(
            R.drawable.ic_stat_heart,
            getString(R.string.action_stop),
            servicePending(ACTION_STOP),
        ).build()
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_heart)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setColor(0xFF00E8FF.toInt())
            .addAction(pauseAction)
            .addAction(stopAction)
            .build()
    }

    private fun loggingNotification(bpm: Int?): Notification {
        val text = bpm?.let { "PULSE is recording · $it bpm" } ?: "Waiting for the strap"
        val stop = NotificationCompat.Action.Builder(
            R.drawable.ic_stat_heart,
            getString(R.string.action_stop),
            servicePending(ACTION_LOG_STOP),
        ).build()
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_heart)
            .setContentTitle(getString(R.string.notification_logging_title))
            .setContentText(text)
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setColor(0xFF00E8FF.toInt())
            .addAction(stop)
            .build()
    }

    private fun openApp(): PendingIntent =
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun servicePending(action: String): PendingIntent {
        val intent = Intent(this, RecordingService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            action.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun foregroundType(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return 0
        return if (BlePermissions.connectGranted(this)) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
        }
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun graph() = (application as PulseApp).graph

    companion object {
        const val CHANNEL_ID = "pulse_recording"
        const val NOTIFICATION_ID = 70
        const val ACTION_START = "com.pixelwebdev.pulse.START"
        const val ACTION_PAUSE = "com.pixelwebdev.pulse.PAUSE"
        const val ACTION_RESUME = "com.pixelwebdev.pulse.RESUME"
        const val ACTION_STOP = "com.pixelwebdev.pulse.STOP"
        const val ACTION_LOG = "com.pixelwebdev.pulse.LOG"
        const val ACTION_LOG_STOP = "com.pixelwebdev.pulse.LOG_STOP"
        const val ACTION_LOG_END = "com.pixelwebdev.pulse.LOG_END"
        private const val NOTIFY_INTERVAL_MS = 20_000L
        private const val BPM_STEP = 5

        @Volatile
        var running: Boolean = false
            private set

        @Volatile
        var logging: Boolean = false

        fun startLogging(context: Context) {
            val intent = Intent(context, RecordingService::class.java).setAction(ACTION_LOG)
            if (running) {
                context.startService(intent)
            } else {
                androidx.core.content.ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stopLogging(context: Context) {
            logging = false
            if (!running) return
            val intent = Intent(context, RecordingService::class.java).setAction(ACTION_LOG_END)
            context.startService(intent)
        }

        fun start(context: Context) {
            val intent = Intent(context, RecordingService::class.java).setAction(ACTION_START)
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        fun send(context: Context, action: String) {
            val intent = Intent(context, RecordingService::class.java).setAction(action)
            if (action == ACTION_START || !running) {
                androidx.core.content.ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
