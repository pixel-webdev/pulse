package com.pixelwebdev.pulse.domain

import kotlin.math.roundToInt

/**
 * Time spent in each zone, in milliseconds. Built by closing the interval that
 * started at the previous sample when the next sample (or a pause) arrives.
 */
data class ZoneTimes(
    val restMs: Long = 0L,
    val fatBurnMs: Long = 0L,
    val cardioMs: Long = 0L,
    val peakMs: Long = 0L,
) {
    fun totalMs(): Long = restMs + fatBurnMs + cardioMs + peakMs

    fun of(zone: HeartRateZone): Long = when (zone) {
        HeartRateZone.REST -> restMs
        HeartRateZone.FAT_BURN -> fatBurnMs
        HeartRateZone.CARDIO -> cardioMs
        HeartRateZone.PEAK -> peakMs
    }

    fun plus(zone: HeartRateZone, deltaMs: Long): ZoneTimes = when (zone) {
        HeartRateZone.REST -> copy(restMs = restMs + deltaMs)
        HeartRateZone.FAT_BURN -> copy(fatBurnMs = fatBurnMs + deltaMs)
        HeartRateZone.CARDIO -> copy(cardioMs = cardioMs + deltaMs)
        HeartRateZone.PEAK -> copy(peakMs = peakMs + deltaMs)
    }
}

data class SessionSummary(
    val zoneDurationMs: Long,
    val avgBpm: Int,
    val minBpm: Int,
    val maxBpm: Int,
    val zones: ZoneTimes,
    val sampleCount: Int,
    val rrCount: Int,
    val avgRrMs: Double?,
)

/**
 * Folds a stream of heart-rate samples into workout stats.
 *
 * The bpm held since the previous sample is credited to that sample's zone for
 * the gap, capped at [MAX_GAP_MS] so a pause or a dropped connection does not
 * inflate one zone. Call [pause] when the athlete pauses; the gap until the
 * next sample is then ignored. [snapshot] also credits the still-open interval
 * up to the same cap, so a live readout can tick between beats.
 *
 * Average bpm is the arithmetic mean of samples, rounded half away from zero.
 */
class SessionAccumulator(private val maxHeartRate: Int) {
    private var zones = ZoneTimes()
    private var lastTimestampMs: Long? = null
    private var lastZone: HeartRateZone? = null
    private var paused = false
    private var bpmSum = 0L
    private var sampleCount = 0
    private var minBpm = Int.MAX_VALUE
    private var maxBpm = Int.MIN_VALUE
    private var rrSum = 0.0
    private var rrCount = 0

    fun onSample(timestampMs: Long, bpm: Int, rrIntervalsMs: List<Double> = emptyList()) {
        val previousTimestamp = lastTimestampMs
        val previousZone = lastZone
        if (!paused && previousTimestamp != null && previousZone != null) {
            credit(previousZone, timestampMs - previousTimestamp)
        }
        paused = false
        lastTimestampMs = timestampMs
        lastZone = ZoneMath.zoneFor(bpm, maxHeartRate)
        bpmSum += bpm.toLong()
        sampleCount += 1
        minBpm = minOf(minBpm, bpm)
        maxBpm = maxOf(maxBpm, bpm)
        rrIntervalsMs.forEach { value ->
            rrSum += value
            rrCount += 1
        }
    }

    fun pause(timestampMs: Long) {
        if (paused) return
        val previousTimestamp = lastTimestampMs
        val previousZone = lastZone
        if (previousTimestamp != null && previousZone != null) {
            credit(previousZone, timestampMs - previousTimestamp)
        }
        paused = true
    }

    fun snapshot(nowMs: Long): SessionSummary {
        var zonesNow = zones
        if (!paused) {
            val previousTimestamp = lastTimestampMs
            val previousZone = lastZone
            if (previousTimestamp != null && previousZone != null) {
                val delta = cappedDelta(nowMs - previousTimestamp)
                zonesNow = zonesNow.plus(previousZone, delta)
            }
        }
        val avg = if (sampleCount == 0) 0 else (bpmSum.toDouble() / sampleCount).roundToInt()
        return SessionSummary(
            zoneDurationMs = zonesNow.totalMs(),
            avgBpm = avg,
            minBpm = if (sampleCount == 0) 0 else minBpm,
            maxBpm = if (sampleCount == 0) 0 else maxBpm,
            zones = zonesNow,
            sampleCount = sampleCount,
            rrCount = rrCount,
            avgRrMs = if (rrCount == 0) null else rrSum / rrCount,
        )
    }

    private fun credit(zone: HeartRateZone, gapMs: Long) {
        zones = zones.plus(zone, cappedDelta(gapMs))
    }

    private fun cappedDelta(gapMs: Long): Long {
        if (gapMs <= 0L) return 0L
        return gapMs.coerceAtMost(MAX_GAP_MS)
    }

    companion object {
        const val MAX_GAP_MS = 2_500L
    }
}

/** Stopwatch that excludes time spent paused. */
class ActiveTimer {
    private var accumulatedMs = 0L
    private var runningFromMs: Long? = null

    val isRunning: Boolean
        get() = runningFromMs != null

    fun start(nowMs: Long) {
        accumulatedMs = 0L
        runningFromMs = nowMs
    }

    fun pause(nowMs: Long) {
        val from = runningFromMs ?: return
        accumulatedMs += (nowMs - from).coerceAtLeast(0L)
        runningFromMs = null
    }

    fun resume(nowMs: Long) {
        if (runningFromMs == null) runningFromMs = nowMs
    }

    fun elapsedMs(nowMs: Long): Long {
        val running = runningFromMs?.let { (nowMs - it).coerceAtLeast(0L) } ?: 0L
        return accumulatedMs + running
    }

    fun restore(accumulatedMs: Long, running: Boolean, nowMs: Long) {
        this.accumulatedMs = accumulatedMs
        runningFromMs = if (running) nowMs else null
    }
}
