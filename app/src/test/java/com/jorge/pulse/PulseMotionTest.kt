package com.jorge.pulse

import com.jorge.pulse.domain.BeatScheduler
import com.jorge.pulse.domain.EcgPath
import com.jorge.pulse.domain.HeartRateZone
import com.jorge.pulse.domain.PulseCurve
import com.jorge.pulse.domain.ZoneLatch
import com.jorge.pulse.domain.ZoneMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PulseMotionTest {
    @Test
    fun lubAndDubMatchTheGaussianCurve() {
        assertEquals(1.090, PulseCurve.scale(0.07, 1.0), 0.01)
        assertEquals(1.048, PulseCurve.scale(0.23, 1.0), 0.01)
        assertEquals(1.0, PulseCurve.scale(0.80, 1.0), 0.01)
        assertEquals(1.0, PulseCurve.glow(0.07, 1.0), 0.02)
        assertEquals(0.55, PulseCurve.glow(0.23, 1.0), 0.03)
    }

    @Test
    fun fastBeatCompressesThePair() {
        assertEquals(0.75, PulseCurve.compression(0.30), 0.001)
        assertEquals(1.0, PulseCurve.compression(0.40), 0.001)
        assertEquals(1.090, PulseCurve.scale(0.07 * 0.75, 0.30), 0.01)
    }

    @Test
    fun twoRrIntervalsDoNotFireOnTheSameFrame() {
        val scheduler = BeatScheduler()
        scheduler.onSample(0.0, 148, listOf(385.0, 391.0))
        val atArrival = scheduler.onFrame(0.0)
        assertEquals(2, atArrival.pending)
        assertTrue(atArrival.beats.isEmpty())

        val first = scheduler.onFrame(0.40)
        assertEquals(1, first.beats.size)
        assertEquals(1, first.pending)

        val between = scheduler.onFrame(0.50)
        assertEquals(1, between.beats.size)

        val second = scheduler.onFrame(0.80)
        assertEquals(2, second.beats.size)
    }

    @Test
    fun missingRrFallsBackToSixtyOverBpm() {
        val scheduler = BeatScheduler()
        scheduler.onSample(0.0, 120, listOf(100.0))
        val frame = scheduler.onFrame(0.0)
        assertEquals(1, frame.pending)
        val fired = scheduler.onFrame(0.40)
        assertEquals(0.5, fired.beats.single().periodSec, 0.001)
    }

    @Test
    fun duplicatePacketWithin200msIsIgnored() {
        val scheduler = BeatScheduler()
        scheduler.onSample(0.0, 120, listOf(500.0, 500.0))
        scheduler.onSample(0.10, 120, listOf(500.0, 500.0))
        assertEquals(2, scheduler.onFrame(0.0).pending)
    }

    @Test
    fun signalLostStopsInventingBeats() {
        val scheduler = BeatScheduler()
        scheduler.onSample(0.0, 60, listOf(1000.0))
        val lost = scheduler.onFrame(5.0)
        assertTrue(lost.signalLost)
        val later = scheduler.onFrame(6.0)
        assertTrue(later.signalLost)
        assertEquals(1.0, later.scale, 0.001)
        assertTrue(later.beats.isEmpty() || later.beats.last().startSec < 5.0)
    }

    @Test
    fun smoothedBpmDoesNotJumpToTheRawSample() {
        val scheduler = BeatScheduler()
        scheduler.onSample(0.0, 100, listOf(600.0))
        scheduler.onSample(1.0, 140, listOf(430.0))
        val bpm = scheduler.onFrame(1.0).displayBpm!!
        assertEquals(100 * 0.65 + 140 * 0.35, bpm, 0.01)
    }

    @Test
    fun zoneHysteresisWaitsPastTheBoundary() {
        val max = ZoneMath.maxHeartRate(ZoneMath.DEFAULT_AGE)
        assertEquals(202, max)
        val latch = ZoneLatch()
        // Continuous 60/70/85% of 202 are 121.2, 141.4, 171.7; hysteresis is 1.5% (~3.0 BPM).
        assertEquals(HeartRateZone.REST, latch.update(100.0, max))
        assertEquals(HeartRateZone.REST, latch.update(123.0, max))
        assertEquals(HeartRateZone.FAT_BURN, latch.update(125.0, max))
        assertEquals(HeartRateZone.FAT_BURN, latch.update(143.0, max))
        assertEquals(HeartRateZone.CARDIO, latch.update(145.0, max))
        assertEquals(HeartRateZone.CARDIO, latch.update(173.0, max))
        assertEquals(HeartRateZone.PEAK, latch.update(176.0, max))
        assertEquals(HeartRateZone.PEAK, latch.update(170.0, max))
        assertEquals(HeartRateZone.CARDIO, latch.update(167.0, max))
    }

    @Test
    fun ecgUnitPathHasAnRPeakAboveTheBaseline() {
        val svg = File("src/main/res/raw/ecg_line.svg").readText()
        val points = EcgPath.pointsFromSvg(svg)
        assertTrue(points.size > 100)
        val peak = EcgPath.yAt(points, 312f)
        val baseline = EcgPath.yAt(points, 10f)
        assertTrue(peak < baseline - 100f)
        assertEquals(280f, baseline, 2f)
    }
}
