package com.pixelwebdev.pulse.domain

/**
 * Turns batched heart-rate notifications into one lub-dub per beat.
 *
 * RR intervals are queued in order. A packet with a BPM but no usable RR
 * (outside 300–2000 ms) schedules a single `60 / BPM` interval. The displayed
 * BPM is a light EWMA (α = 0.35). The intervals used for timing are not smoothed.
 */
class BeatScheduler {
    private val queue = ArrayDeque<Double>()
    private var nextBeatAt: Double? = null
    private var beatStart: Double? = null
    private var beatPeriod = 1.0
    private var predicted = 1.0
    private var lastSampleAt: Double? = null
    private var displayBpm = 0.0
    private var hasBpm = false
    private var lost = false
    private val beats = ArrayDeque<BeatMark>()
    private var lastKey: String? = null
    private var lastKeyAt = -10.0

    fun reset() {
        queue.clear()
        nextBeatAt = null
        beatStart = null
        beats.clear()
        lost = false
        lastSampleAt = null
        lastKey = null
    }

    fun onSample(nowSec: Double, bpm: Int, rrMillis: List<Double>) {
        if (bpm <= 0 || bpm > 220) return
        val key = packetKey(bpm, rrMillis)
        if (key == lastKey && nowSec - lastKeyAt < 0.200) return
        lastKey = key
        lastKeyAt = nowSec

        if (lost) {
            queue.clear()
            nextBeatAt = null
            beatStart = null
            beats.clear()
            lost = false
        }

        displayBpm = if (!hasBpm) bpm.toDouble() else 0.35 * bpm + 0.65 * displayBpm
        hasBpm = true

        val gap = lastSampleAt?.let { nowSec - it } ?: 0.0
        if (gap > 1.5) {
            queue.clear()
            nextBeatAt = null
        }
        lastSampleAt = nowSec

        val valid = rrMillis.map { it / 1000.0 }.filter { it in 0.300..2.000 }
        if (valid.isEmpty()) {
            queue.addLast(60.0 / bpm)
        } else {
            valid.forEach { queue.addLast(it) }
        }
        trimQueue()

        if (nextBeatAt == null) {
            val first = queue.firstOrNull() ?: (60.0 / bpm)
            predicted = first
            nextBeatAt = nowSec + minOf(TARGET_BUFFER_SEC, first)
        }
    }

    fun onFrame(nowSec: Double): Frame {
        val since = lastSampleAt?.let { nowSec - it }
        val signalLost = since != null && since >= SIGNAL_LOST_SEC
        val stale = since != null && since >= STALE_SEC && !signalLost
        if (signalLost) {
            if (!lost) {
                queue.clear()
                nextBeatAt = null
                lost = true
            }
        } else {
            var guard = 0
            while (nextBeatAt != null && nowSec + 1e-9 >= nextBeatAt!! && guard < 6) {
                guard++
                val start = if (nextBeatAt!! < nowSec - 0.250) nowSec else nextBeatAt!!
                val period = popPeriod()
                beatStart = start
                beatPeriod = period
                nextBeatAt = start + period
                beats.addLast(BeatMark(start, period))
                while (queue.isNotEmpty() && nextBeatAt!! < nowSec - 0.250) {
                    val caught = popPeriod()
                    beatStart = nowSec
                    beatPeriod = caught
                    nextBeatAt = nowSec + caught
                    beats.addLast(BeatMark(nowSec, caught))
                }
            }
        }
        while (beats.isNotEmpty() && beats.first().startSec < nowSec - 3.4) {
            beats.removeFirst()
        }
        val tau = beatStart?.let { (nowSec - it).coerceAtLeast(0.0) } ?: 10.0
        val pulsing = !signalLost && beatStart != null
        return Frame(
            scale = if (pulsing) PulseCurve.scale(tau, beatPeriod) else 1.0,
            glow = if (pulsing) PulseCurve.glow(tau, beatPeriod) else 0.0,
            displayBpm = if (hasBpm) displayBpm else null,
            beats = beats.toList(),
            pending = queue.size,
            signalLost = signalLost,
            stale = stale,
        )
    }

    private fun popPeriod(): Double {
        val raw = if (queue.isNotEmpty()) queue.removeFirst() else predicted
        val clamped = raw.coerceIn(0.30, 2.0)
        predicted = 0.4 * clamped + 0.6 * predicted
        return clamped
    }

    private fun trimQueue() {
        var total = queue.sum()
        while (queue.size > 1 && total > 1.5) {
            total -= queue.removeFirst()
        }
    }

    private fun packetKey(bpm: Int, rrMillis: List<Double>): String = buildString {
        append(bpm)
        append(':')
        rrMillis.forEach { append((it * 10.0).toInt()).append(',') }
    }

    data class BeatMark(val startSec: Double, val periodSec: Double)

    data class Frame(
        val scale: Double,
        val glow: Double,
        val displayBpm: Double?,
        val beats: List<BeatMark>,
        val pending: Int,
        val signalLost: Boolean,
        val stale: Boolean,
    )

    companion object {
        const val TARGET_BUFFER_SEC = 0.40
        const val STALE_SEC = 2.5
        const val SIGNAL_LOST_SEC = 5.0
    }
}
