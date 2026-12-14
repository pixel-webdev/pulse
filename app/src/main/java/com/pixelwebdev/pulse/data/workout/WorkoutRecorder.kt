package com.pixelwebdev.pulse.data.workout

import com.pixelwebdev.pulse.data.db.PulseDatabase
import com.pixelwebdev.pulse.data.db.SampleEntity
import com.pixelwebdev.pulse.data.db.SessionEntity
import com.pixelwebdev.pulse.data.monitor.HeartRateMonitor
import com.pixelwebdev.pulse.data.monitor.HeartReading
import com.pixelwebdev.pulse.data.settings.SettingsStore
import com.pixelwebdev.pulse.domain.ActiveTimer
import com.pixelwebdev.pulse.domain.RequeueingBuffer
import com.pixelwebdev.pulse.domain.RrCodec
import com.pixelwebdev.pulse.domain.SessionAccumulator
import com.pixelwebdev.pulse.domain.SessionSummary
import com.pixelwebdev.pulse.domain.ZoneMath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId

enum class WorkoutPhase {
    Idle,
    Running,
    Paused,
}

data class WorkoutSnapshot(
    val sessionId: Long,
    val phase: WorkoutPhase,
    val startedAt: Long,
    val elapsedMs: Long,
    val summary: SessionSummary,
    val maxHr: Int,
    val age: Int,
    val title: String,
)

class WorkoutRecorder(
    private val database: PulseDatabase,
    private val monitor: HeartRateMonitor,
    private val settings: SettingsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val dao = database.sessions()

    private val _workout = MutableStateFlow<WorkoutSnapshot?>(null)
    val workout: StateFlow<WorkoutSnapshot?> = _workout.asStateFlow()

    @Volatile
    var serviceRunning: Boolean = false

    private var sessionId: Long? = null
    private var phase = WorkoutPhase.Idle
    private var title = "Workout"
    private var age = ZoneMath.DEFAULT_AGE
    private var maxHr = ZoneMath.maxHeartRate(ZoneMath.DEFAULT_AGE)
    private var startedAt = 0L
    private var accumulator = SessionAccumulator(maxHr)
    private val timer = ActiveTimer()
    private var lastSampleAt = 0L
    private val buffer = RequeueingBuffer<SampleEntity, Long> { it.timestamp }
    private var ticker: Job? = null
    private var collectJob: Job? = null
    private var flushJob: Job? = null

    fun start() {
        if (collectJob != null) return
        collectJob = scope.launch {
            monitor.state.collect { state ->
                val reading = state.reading ?: return@collect
                onReading(reading)
            }
        }
        flushJob = scope.launch {
            while (isActive) {
                delay(FLUSH_MS)
                try {
                    flush()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The batch is back in the queue. Try again on the next tick.
                }
            }
        }
    }

    /** Writes any buffered samples now. A failed write keeps them queued. */
    suspend fun flush() {
        mutex.withLock { flushLocked(System.currentTimeMillis()) }
    }

    /** For callers that are about to be cancelled, such as the service in onDestroy. */
    fun flushAsync() {
        scope.launch {
            try {
                flush()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
            }
        }
    }

    suspend fun startOrContinue() {
        mutex.withLock {
            if (phase != WorkoutPhase.Idle) {
                publish(System.currentTimeMillis())
                return
            }
            val open = dao.openSession()
            if (open != null) recover(open) else createNew()
        }
        ensureTicker()
    }

    suspend fun pause() {
        mutex.withLock {
            if (phase != WorkoutPhase.Running) return
            val now = System.currentTimeMillis()
            accumulator.pause(now)
            timer.pause(now)
            phase = WorkoutPhase.Paused
            flushLocked(now)
            persist(now, "paused")
            publish(now)
        }
    }

    suspend fun resume() {
        mutex.withLock {
            if (phase != WorkoutPhase.Paused) return
            val now = System.currentTimeMillis()
            timer.resume(now)
            phase = WorkoutPhase.Running
            persist(now, "running")
            publish(now)
        }
    }

    suspend fun stop() {
        mutex.withLock { finishLocked(System.currentTimeMillis()) }
        ticker?.cancel()
    }

    suspend fun finalizeAbandoned() {
        mutex.withLock {
            if (serviceRunning || phase != WorkoutPhase.Idle) return
            val open = dao.openSession() ?: return
            val samples = dao.samples(open.id)
            val rebuilt = SessionAccumulator(open.maxHr)
            samples.forEach { sample ->
                rebuilt.onSample(sample.timestamp, sample.bpm, RrCodec.decode(sample.rr))
            }
            val end = maxOf(open.updatedAt, samples.lastOrNull()?.timestamp ?: open.startedAt)
            rebuilt.pause(end)
            val summary = rebuilt.snapshot(end)
            dao.finish(
                id = open.id,
                endedAt = end,
                elapsedMs = open.elapsedMs,
                avgBpm = summary.avgBpm,
                maxBpm = summary.maxBpm,
                minBpm = summary.minBpm,
                restMs = summary.zones.restMs,
                fatBurnMs = summary.zones.fatBurnMs,
                cardioMs = summary.zones.cardioMs,
                peakMs = summary.zones.peakMs,
                sampleCount = summary.sampleCount,
            )
        }
    }

    private suspend fun onReading(reading: HeartReading) {
        mutex.withLock {
            if (phase != WorkoutPhase.Running) return
            if (reading.timestampMs == lastSampleAt) return
            lastSampleAt = reading.timestampMs
            accumulator.onSample(reading.timestampMs, reading.bpm, reading.rrMs)
            val id = sessionId ?: return
            val zone = ZoneMath.zoneFor(reading.bpm, maxHr)
            buffer.add(
                SampleEntity(
                    sessionId = id,
                    timestamp = reading.timestampMs,
                    bpm = reading.bpm,
                    zone = zone.name,
                    rr = RrCodec.encode(reading.rrMs),
                ),
            )
            publish(reading.timestampMs)
        }
    }

    private suspend fun flushLocked(now: Long) {
        if (buffer.size() == 0) return
        if (!buffer.flush { dao.insertSamples(it) }) return
        if (phase != WorkoutPhase.Idle) {
            val state = if (phase == WorkoutPhase.Paused) "paused" else "running"
            persist(now, state)
        }
    }

    private suspend fun createNew() {
        val prefs = settings.current()
        val now = System.currentTimeMillis()
        age = prefs.age
        maxHr = ZoneMath.maxHeartRate(prefs.age)
        accumulator = SessionAccumulator(maxHr)
        timer.start(now)
        title = titleFor(now)
        startedAt = now
        phase = WorkoutPhase.Running
        lastSampleAt = 0L
        val monitorState = monitor.state.value
        val id = dao.insertSession(
            SessionEntity(
                title = title,
                startedAt = now,
                endedAt = 0L,
                updatedAt = now,
                elapsedMs = 0L,
                age = age,
                maxHr = maxHr,
                avgBpm = 0,
                maxBpm = 0,
                minBpm = 0,
                restMs = 0L,
                fatBurnMs = 0L,
                cardioMs = 0L,
                peakMs = 0L,
                sampleCount = 0,
                source = "ble",
                deviceName = monitorState.deviceName,
                deviceAddress = monitorState.deviceAddress,
                state = "running",
            ),
        )
        sessionId = id
        publish(now)
    }

    private suspend fun recover(open: SessionEntity) {
        val samples = dao.samples(open.id)
        val rebuilt = SessionAccumulator(open.maxHr)
        samples.forEach { sample ->
            rebuilt.onSample(sample.timestamp, sample.bpm, RrCodec.decode(sample.rr))
        }
        accumulator = rebuilt
        sessionId = open.id
        title = open.title
        age = open.age
        maxHr = open.maxHr
        startedAt = open.startedAt
        lastSampleAt = samples.lastOrNull()?.timestamp ?: 0L
        val now = System.currentTimeMillis()
        if (open.state == "paused") {
            phase = WorkoutPhase.Paused
            timer.restore(open.elapsedMs, running = false, nowMs = now)
        } else {
            phase = WorkoutPhase.Running
            timer.restore(open.elapsedMs, running = true, nowMs = now)
        }
        publish(now)
    }

    private suspend fun finishLocked(now: Long) {
        if (phase == WorkoutPhase.Idle) return
        flushLocked(now)
        if (phase == WorkoutPhase.Running) {
            accumulator.pause(now)
            timer.pause(now)
        }
        val id = sessionId
        val summary = accumulator.snapshot(now)
        if (id != null) {
            dao.finish(
                id = id,
                endedAt = now,
                elapsedMs = timer.elapsedMs(now),
                avgBpm = summary.avgBpm,
                maxBpm = summary.maxBpm,
                minBpm = summary.minBpm,
                restMs = summary.zones.restMs,
                fatBurnMs = summary.zones.fatBurnMs,
                cardioMs = summary.zones.cardioMs,
                peakMs = summary.zones.peakMs,
                sampleCount = summary.sampleCount,
            )
        }
        phase = WorkoutPhase.Idle
        sessionId = null
        _workout.value = null
    }

    private suspend fun persist(now: Long, state: String) {
        val id = sessionId ?: return
        val summary = accumulator.snapshot(now)
        dao.updateProgress(
            id = id,
            updatedAt = now,
            elapsedMs = timer.elapsedMs(now),
            avgBpm = summary.avgBpm,
            maxBpm = summary.maxBpm,
            minBpm = summary.minBpm,
            restMs = summary.zones.restMs,
            fatBurnMs = summary.zones.fatBurnMs,
            cardioMs = summary.zones.cardioMs,
            peakMs = summary.zones.peakMs,
            sampleCount = summary.sampleCount,
            state = state,
        )
    }

    private fun publish(now: Long) {
        val id = sessionId ?: return
        _workout.value = WorkoutSnapshot(
            sessionId = id,
            phase = phase,
            startedAt = startedAt,
            elapsedMs = timer.elapsedMs(now),
            summary = accumulator.snapshot(now),
            maxHr = maxHr,
            age = age,
            title = title,
        )
    }

    private fun ensureTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                delay(1_000)
                mutex.withLock {
                    if (phase == WorkoutPhase.Idle) return@withLock
                    publish(System.currentTimeMillis())
                }
            }
        }
    }

    private fun titleFor(epochMs: Long): String {
        val hour = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).hour
        return when (hour) {
            in 5..10 -> "Morning workout"
            in 11..16 -> "Afternoon workout"
            else -> "Evening workout"
        }
    }

    private companion object {
        const val FLUSH_MS = 15_000L
    }
}
