package com.pixelwebdev.pulse.data.sim

import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A repeating kettlebell-style heart-rate wave used by the debug simulator.
 * Work climbs for 40 seconds, then recovers for 20. The value depends only on
 * the timestamp, so a chart can be back-filled and then continue seamlessly.
 */
object HrWave {
    fun bpmAt(epochMs: Long): Int {
        val seconds = epochMs / 1000.0
        val phase = ((seconds % CYCLE_SECONDS) + CYCLE_SECONDS) % CYCLE_SECONDS
        val target = if (phase < WORK_SECONDS) {
            116.0 + (phase / WORK_SECONDS) * 42.0
        } else {
            158.0 - ((phase - WORK_SECONDS) / REST_SECONDS) * 34.0
        }
        val wobble = sin(seconds * 0.85) * 3.0
        return (target + wobble).roundToInt().coerceIn(55, 190)
    }

    fun rrAt(bpm: Int, epochMs: Long): List<Double> {
        if (bpm <= 0) return emptyList()
        val base = 60_000.0 / bpm
        val jitter = sin(epochMs / 280.0) * 10.0
        return if (base < 650.0) {
            listOf(base + jitter, (base - jitter * 0.4).coerceAtLeast(250.0))
        } else {
            listOf(base + jitter)
        }
    }

    private const val CYCLE_SECONDS = 60.0
    private const val WORK_SECONDS = 40.0
    private const val REST_SECONDS = 20.0
}
