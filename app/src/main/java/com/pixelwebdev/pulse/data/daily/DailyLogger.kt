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
import com.pixelwebdev.pulse.domain.RequeueingBuffer
import com.pixelwebdev.pulse.domain.RrCodec
import com.pixelwebdev.pulse.domain.ZoneMath
import com.pixelwebdev.pulse.service.RecordingService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * Writes at most one heart-rate row per second while all-day recording is on
 * and the strap is connected. Rows are buffered and flushed every 15 seconds,
 * and again when the link drops, the screen turns off, the service ends, or the user stops.
 * A failed write puts the batch back in the queue. The CSV columns are unchanged.
 * No wake lock: the foreground service only keeps the process eligible for BLE callbacks.
 *
 * A reconnect that is still in progress does not end the day. The 45 second grace
 * only runs after the radio has gone idle, so a brief blip keeps the log.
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
    private val buffer = RequeueingBuffer<DailySampleEntity, Long> { it.epochSecond }

    @Volatile
    var userStopped: Boolean = false

    @Volatile
    var active: Boolean = false
        private set

    /** Drive (or anything else) hears that a batch landed in the database. */
    var onFlushed: () -> Unit = {}

    /** Recording ended, so the latest batch should upload even inside the quiet gap. */
    var onStopped: () -> Unit = {}

    private var lastWrittenSecond = Long.MIN_VALUE
    private var disconnectedAt: Long? = null
    private var sawAllDay = true
    private var prunedOn: LocalDate? = null
    private var latestPrefs = UserSettings()
    private var flushJob: Job? = null

    fun start() {
        if (flushJob != null) return
        flushJob = scope.launch {
            while (isActive) {
                delay(FLUSH_MS)
                flush()
            }
        }
        scope.launch {
            combine(monitor.state, settings.settings, recorder.workout) { monitorState, prefs, workout ->
                Triple(monitorState, prefs, workout)
            }.collect { (monitorState, prefs, workout) ->
                latestPrefs = prefs
                if (!prefs.allDay) {
                    flush()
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
                val linked = monitorState.connection == ConnectionStatus.Connected
                val linking = monitorState.connection == ConnectionStatus.Reconnecting ||
                    monitorState.connection == ConnectionStatus.Connecting
                if (!linked) {
                    if (disconnectedAt == null) {
                        disconnectedAt = System.currentTimeMillis()
                        flush()
                    }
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
                val entity = DailySampleEntity(
                    day = DailyLog.localDate(reading.timestampMs, ZoneId.systemDefault()).toString(),
                    epochSecond = second,
                    timestamp = reading.timestampMs,
                    bpm = reading.bpm,
                    rr = RrCodec.encode(reading.rrMs),
                    zone = zone.name,
                    sessionId = sessionId,
                )
                if (buffer.add(entity)) lastWrittenSecond = second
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
        scope.launch {
            flush()
            onStopped()
        }
    }

    suspend fun flush() {
        if (buffer.size() == 0) return
        if (!buffer.flush { dao.insertAll(it) }) return
        pruneIfDue(latestPrefs)
        onFlushed()
    }

    /** For callers that are about to be cancelled, such as the service in onDestroy. */
    fun flushAsync() {
        scope.launch { flush() }
    }

    suspend fun bufferedToday(day: String): Int = buffer.count { it.day == day }

    private fun stopFromDisconnect() {
        userStopped = true
        active = false
        disconnectedAt = null
        monitor.releaseConnection()
        if (recorder.workout.value == null) {
            RecordingService.stopLogging(context)
        }
        scope.launch {
            flush()
            onStopped()
        }
    }

    private suspend fun pruneIfDue(prefs: UserSettings) {
        val today = LocalDate.now()
        if (prunedOn == today) return
        prunedOn = today
        val keep = prefs.keepDays
        if (keep <= 0) return
        val drop = DailyLog.daysToDrop(
            days = dao.days().map { LocalDate.parse(it) },
            today = today,
            keepDays = keep,
        )
        if (drop.isNotEmpty()) dao.deleteDays(drop.map { it.toString() })
    }

    companion object {
        const val DISCONNECT_GRACE_MS = 45_000L
        const val FLUSH_MS = 15_000L
    }
}
