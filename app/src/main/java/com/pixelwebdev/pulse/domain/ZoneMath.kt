package com.pixelwebdev.pulse.domain

/**
 * Four training zones as a percentage of estimated max heart rate (220 − age).
 *
 * Percent is integer division: `(bpm * 100) / maxHeartRate`.
 * - Rest: under 60% (the named band is 50–60%; slower readings stay Rest)
 * - Fat burn: 60% up to but not including 70%
 * - Cardio: 70% up to but not including 85%
 * - Peak: 85% and above
 *
 * A non-positive reading is Rest. Max heart rate must be positive.
 */
enum class HeartRateZone(val label: String) {
    REST("Rest"),
    FAT_BURN("Fat burn"),
    CARDIO("Cardio"),
    PEAK("Peak"),
}

object ZoneMath {
    const val DEFAULT_AGE = 18

    fun maxHeartRate(ageYears: Int): Int = 220 - ageYears

    fun percentOfMax(bpm: Int, maxHeartRate: Int): Int {
        require(maxHeartRate > 0) { "maxHeartRate must be positive" }
        if (bpm <= 0) return 0
        return ((bpm.toLong() * 100L) / maxHeartRate.toLong()).toInt()
    }

    fun zoneFor(bpm: Int, maxHeartRate: Int): HeartRateZone {
        require(maxHeartRate > 0) { "maxHeartRate must be positive" }
        if (bpm <= 0) return HeartRateZone.REST
        val percent = bpm.toLong() * 100L / maxHeartRate.toLong()
        return when {
            percent < 60L -> HeartRateZone.REST
            percent < 70L -> HeartRateZone.FAT_BURN
            percent < 85L -> HeartRateZone.CARDIO
            else -> HeartRateZone.PEAK
        }
    }

    /**
     * First bpm (inclusive) that falls in fat burn, cardio, and peak for [maxHeartRate].
     * Anything below [fatBurnStarts] is rest.
     */
    fun bounds(maxHeartRate: Int): Bounds {
        require(maxHeartRate > 0) { "maxHeartRate must be positive" }
        return Bounds(
            fatBurnStarts = firstBpmAtPercent(maxHeartRate, 60),
            cardioStarts = firstBpmAtPercent(maxHeartRate, 70),
            peakStarts = firstBpmAtPercent(maxHeartRate, 85),
        )
    }

    fun zonePercentLabel(zone: HeartRateZone): String = when (zone) {
        HeartRateZone.REST -> "50–60%"
        HeartRateZone.FAT_BURN -> "60–70%"
        HeartRateZone.CARDIO -> "70–85%"
        HeartRateZone.PEAK -> "85–100%"
    }

    private fun firstBpmAtPercent(maxHeartRate: Int, percent: Int): Int {
        val numerator = percent.toLong() * maxHeartRate.toLong()
        return ((numerator + 99L) / 100L).toInt()
    }

    data class Bounds(
        val fatBurnStarts: Int,
        val cardioStarts: Int,
        val peakStarts: Int,
    )
}
