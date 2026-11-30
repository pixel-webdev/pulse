package com.pixelwebdev.pulse.domain

/**
 * Live zone with 1.5% of max-HR hysteresis so a reading sitting on a boundary
 * does not flicker the color. The first sample snaps to the raw band. Later
 * samples move only after they clear the boundary by the hysteresis margin.
 *
 * Session time-in-zone still uses [ZoneMath.zoneFor], which is the integer
 * percent the unit tests lock. This latch is for the live heart, numeral,
 * chip, and ECG only.
 */
class ZoneLatch {
    private var zone: HeartRateZone? = null
    private var maxHr: Int = -1

    fun update(bpm: Double, maxHr: Int): HeartRateZone {
        if (this.maxHr != maxHr) {
            this.maxHr = maxHr
            zone = null
        }
        val restTop = 0.60 * maxHr
        val fatTop = 0.70 * maxHr
        val cardioTop = 0.85 * maxHr
        val margin = 0.015 * maxHr
        val held = zone
        if (held == null) {
            val initial = rawZone(bpm, restTop, fatTop, cardioTop)
            zone = initial
            return initial
        }
        var next: HeartRateZone = held
        var hops = 0
        while (hops < 3) {
            val stepped = step(next, bpm, restTop, fatTop, cardioTop, margin)
            if (stepped == next) break
            next = stepped
            hops += 1
        }
        zone = next
        return next
    }

    fun current(): HeartRateZone? = zone

    private fun rawZone(bpm: Double, restTop: Double, fatTop: Double, cardioTop: Double): HeartRateZone =
        when {
            bpm < restTop -> HeartRateZone.REST
            bpm < fatTop -> HeartRateZone.FAT_BURN
            bpm < cardioTop -> HeartRateZone.CARDIO
            else -> HeartRateZone.PEAK
        }

    private fun step(
        zone: HeartRateZone,
        bpm: Double,
        restTop: Double,
        fatTop: Double,
        cardioTop: Double,
        margin: Double,
    ): HeartRateZone = when (zone) {
        HeartRateZone.REST -> if (bpm >= restTop + margin) HeartRateZone.FAT_BURN else zone
        HeartRateZone.FAT_BURN -> when {
            bpm >= fatTop + margin -> HeartRateZone.CARDIO
            bpm < restTop - margin -> HeartRateZone.REST
            else -> zone
        }
        HeartRateZone.CARDIO -> when {
            bpm >= cardioTop + margin -> HeartRateZone.PEAK
            bpm < fatTop - margin -> HeartRateZone.FAT_BURN
            else -> zone
        }
        HeartRateZone.PEAK -> if (bpm < cardioTop - margin) HeartRateZone.CARDIO else zone
    }
}
