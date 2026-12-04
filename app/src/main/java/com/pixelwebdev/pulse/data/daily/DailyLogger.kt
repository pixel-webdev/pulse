package com.pixelwebdev.pulse.data.daily

import android.content.Context
import com.pixelwebdev.pulse.data.db.DailySampleEntity
import com.pixelwebdev.pulse.data.db.PulseDatabase
import com.pixelwebdev.pulse.data.monitor.ConnectionStatus
import com.pixelwebdev.pulse.data.monitor.HeartRateMonitor
import com.pixelwebdev.pulse.data.settings.SettingsStore
import com.pixelwebdev.pulse.data.settings.UserSettings
import com.pixelwebdev.pulse.data.workout.WorkoutPhase
import com.pixelwebdev.pulse.data.workout.WorkoutRecorder
import com.pixelwebdev.pulse.domain.DailyLog
import com.pixelwebdev.pulse.domain.RrCodec
import com.pixelwebdev.pulse.domain.ZoneMath
import com.pixelwebdev.pulse.service.RecordingService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * Writes at most one heart-rate row per second while all-day recording is on
 * and the strap (or the debug simulator) is connected. No wake lock: the
 * foreground service only keeps the process eligible for BLE callbacks.
 */
class DailyLogger(
    private val context: Context,
    private val database: PulseDatabase,
    private val monitor: HeartRateMonitor,
    private val settings: SettingsStore,
    private val recorder: WorkoutRecorder,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dao = database.daily()

    @Volatile
    var userStopped: Boolean = false

    @Volatile
    var active: Boolean = false
        private set

    private var lastWrittenSecond = Long.MIN_VALUE
    private var disconnectedAt: Long? = null
    private var sawAllDay = true

    fun start() {
        scope.launch {
            combine(monitor.state, settings.settings, recorder.workout) { monitorState, prefs, workout ->
                Triple(monitorState, prefs, workout)
            }.collect { (monitorState, prefs, workout) ->
                if (!prefs.allDay) {
                    active = false
                    if (sawAllDay && recorder.workout.value == null) {
                        RecordingService.stopLogging(context)
                    }
                    sawAllDay = false
                    return@collect
                }
                if (!sawAllDay) {
                    userStopped = false
                    monitor.suppressAutoReconnect = false
                }
                sawAllDay = true
                if (userStopped) {
                    active = false
                    return@collect
                }
                val linked = monitorState.connection == ConnectionStatus.Connected || monitorState.simulator
                val linking = monitorState.connection == ConnectionStatus.Reconnecting ||
                    monitorState.connection == ConnectionStatus.Connecting
                if (!linked) {
                    if (disconnectedAt == null) disconnectedAt = System.currentTimeMillis()
                    val quietFor = System.currentTimeMillis() - (disconnectedAt ?: 0L)
                    val gaveUp = !linking && quietFor > DISCONNECT_GRACE_MS
                    if (gaveUp && active) {
                        stopFromDisconnect()
                    }
                    return@collect
                }
                disconnectedAt = null
                active = true
                if (!RecordingService.running) {
                    try {
                        RecordingService.startLogging(context)
                    } catch (_: IllegalStateException) {
                        // Android 12+ can refuse a background start. The activity retries.
                    }
                }
                val reading = monitorState.reading ?: return@collect
                val second = reading.timestampMs / 1000L
                if (second == lastWrittenSecond) return@collect
                val sessionId = workout?.takeIf { it.phase != WorkoutPhase.Idle }?.sessionId
                val zone = ZoneMath.zoneFor(reading.bpm, ZoneMath.maxHeartRate(prefs.age))
                val inserted = dao.insert(
                    DailySampleEntity(
                        day = DailyLog.localDate(reading.timestampMs, ZoneId.systemDefault()).toString(),
                        epochSecond = second,
                        timestamp = reading.timestampMs,
                        bpm = reading.bpm,
                        rr = RrCodec.encode(reading.rrMs),
                        zone = zone.name,
                        sessionId = sessionId,
                    ),
                )
                if (inserted != -1L) lastWrittenSecond = second
                prune(prefs)
            }
        }
    }

    fun allowRecording() {
        userStopped = false
        monitor.suppressAutoReconnect = false
    }

    fun stopFromUser() {
        userStopped = true
        active = false
        disconnectedAt = null
        monitor.releaseConnection()
    }

    private fun stopFromDisconnect() {
        userStopped = true
        active = false
        disconnectedAt = null
        monitor.releaseConnection()
        if (recorder.workout.value == null) {
            RecordingService.stopLogging(context)
        }
    }

    private suspend fun prune(prefs: UserSettings) {
        val keep = prefs.keepDays
        if (keep <= 0) return
        val drop = DailyLog.daysToDrop(
            days = dao.days().map { LocalDate.parse(it) },
            today = LocalDate.now(),
            keepDays = keep,
        )
        if (drop.isNotEmpty()) dao.deleteDays(drop.map { it.toString() })
    }

    companion object {
        const val DISCONNECT_GRACE_MS = 45_000L
    }
}
