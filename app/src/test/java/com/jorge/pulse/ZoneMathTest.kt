package com.jorge.pulse

import com.jorge.pulse.domain.HeartRateZone
import com.jorge.pulse.domain.ZoneMath
import org.junit.Assert.assertEquals
import org.junit.Test

class ZoneMathTest {
    @Test
    fun estimatedMaxHeartRate() {
        assertEquals(202, ZoneMath.maxHeartRate(18))
        assertEquals(200, ZoneMath.maxHeartRate(20))
        assertEquals(160, ZoneMath.maxHeartRate(60))
        assertEquals(18, ZoneMath.DEFAULT_AGE)
        assertEquals(202, ZoneMath.maxHeartRate(ZoneMath.DEFAULT_AGE))
    }

    @Test
    fun cleanBoundariesAtMax200() {
        assertEquals(HeartRateZone.REST, ZoneMath.zoneFor(119, 200))
        assertEquals(HeartRateZone.FAT_BURN, ZoneMath.zoneFor(120, 200))
        assertEquals(HeartRateZone.FAT_BURN, ZoneMath.zoneFor(139, 200))
        assertEquals(HeartRateZone.CARDIO, ZoneMath.zoneFor(140, 200))
        assertEquals(HeartRateZone.CARDIO, ZoneMath.zoneFor(169, 200))
        assertEquals(HeartRateZone.PEAK, ZoneMath.zoneFor(170, 200))
        assertEquals(HeartRateZone.PEAK, ZoneMath.zoneFor(220, 200))
    }

    @Test
    fun defaultAgeThresholds() {
        val max = ZoneMath.maxHeartRate(ZoneMath.DEFAULT_AGE)
        assertEquals(202, max)
        assertEquals(HeartRateZone.REST, ZoneMath.zoneFor(121, max))
        assertEquals(HeartRateZone.FAT_BURN, ZoneMath.zoneFor(122, max))
        assertEquals(HeartRateZone.FAT_BURN, ZoneMath.zoneFor(141, max))
        assertEquals(HeartRateZone.CARDIO, ZoneMath.zoneFor(142, max))
        assertEquals(HeartRateZone.CARDIO, ZoneMath.zoneFor(171, max))
        assertEquals(HeartRateZone.PEAK, ZoneMath.zoneFor(172, max))

        val bounds = ZoneMath.bounds(max)
        assertEquals(122, bounds.fatBurnStarts)
        assertEquals(142, bounds.cardioStarts)
        assertEquals(172, bounds.peakStarts)
    }

    @Test
    fun nonPositiveReadingIsRest() {
        val max = ZoneMath.maxHeartRate(ZoneMath.DEFAULT_AGE)
        assertEquals(HeartRateZone.REST, ZoneMath.zoneFor(0, max))
        assertEquals(HeartRateZone.REST, ZoneMath.zoneFor(-5, max))
        assertEquals(0, ZoneMath.percentOfMax(0, max))
    }

    @Test
    fun boundsMatchZoneClassificationAcrossAges() {
        listOf(150, 160, 190, 200, 202).forEach { max ->
            val bounds = ZoneMath.bounds(max)
            for (bpm in 0..230) {
                val zone = ZoneMath.zoneFor(bpm, max)
                val expected = when {
                    bpm < bounds.fatBurnStarts -> HeartRateZone.REST
                    bpm < bounds.cardioStarts -> HeartRateZone.FAT_BURN
                    bpm < bounds.peakStarts -> HeartRateZone.CARDIO
                    else -> HeartRateZone.PEAK
                }
                assertEquals("bpm $bpm of max $max", expected, zone)
            }
        }
    }

    @Test
    fun styleGuideBandLabels() {
        assertEquals("50–60%", ZoneMath.zonePercentLabel(HeartRateZone.REST))
        assertEquals("60–70%", ZoneMath.zonePercentLabel(HeartRateZone.FAT_BURN))
        assertEquals("70–85%", ZoneMath.zonePercentLabel(HeartRateZone.CARDIO))
        assertEquals("85–100%", ZoneMath.zonePercentLabel(HeartRateZone.PEAK))
    }

    @Test
    fun percentUsesIntegerDivision() {
        val max = ZoneMath.maxHeartRate(ZoneMath.DEFAULT_AGE)
        assertEquals(59, ZoneMath.percentOfMax(121, max))
        assertEquals(60, ZoneMath.percentOfMax(122, max))
        assertEquals(85, ZoneMath.percentOfMax(172, max))
        assertEquals(100, ZoneMath.percentOfMax(200, 200))
    }

    @Test(expected = IllegalArgumentException::class)
    fun zeroMaxHeartRateIsRejected() {
        ZoneMath.zoneFor(80, 0)
    }
}
