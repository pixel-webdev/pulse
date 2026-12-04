package com.pixelwebdev.pulse

import com.pixelwebdev.pulse.domain.HeartRateParser
import com.pixelwebdev.pulse.domain.SensorContact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartRateParserTest {
    @Test
    fun eightBitHeartRateOnly() {
        val measurement = HeartRateParser.parse(byteArrayOf(0x00, 72))
        requireNotNull(measurement)
        assertEquals(72, measurement.bpm)
        assertNull(measurement.energyExpended)
        assertTrue(measurement.rrIntervalsMs.isEmpty())
        assertEquals(SensorContact.Unsupported, measurement.sensorContact)
    }

    @Test
    fun eightBitValueAbove127IsUnsigned() {
        // 0xC8 is 200. A signed read of that byte would come out negative.
        val measurement = HeartRateParser.parse(byteArrayOf(0x00, 0xC8.toByte()))
        requireNotNull(measurement)
        assertEquals(200, measurement.bpm)
    }

    @Test
    fun sixteenBitLittleEndian() {
        // 300 bpm = 0x012C, little-endian payload 2C 01. Flag bit 0 set.
        val measurement = HeartRateParser.parse(byteArrayOf(0x01, 0x2C, 0x01))
        requireNotNull(measurement)
        assertEquals(300, measurement.bpm)
        assertTrue(measurement.rrIntervalsMs.isEmpty())
    }

    @Test
    fun sixteenBitHighByteOnlyWouldBeWrongIfEndiannessFlipped() {
        // 128 bpm = 0x0080, little-endian 80 00.
        val measurement = HeartRateParser.parse(byteArrayOf(0x01, 0x80.toByte(), 0x00))
        requireNotNull(measurement)
        assertEquals(128, measurement.bpm)
    }

    @Test
    fun singleRrIntervalConvertsFrom1024ths() {
        // Flag 0x10, 60 bpm, one RR of 1024 units = 1000 ms.
        val measurement = HeartRateParser.parse(byteArrayOf(0x10, 60, 0x00, 0x04))
        requireNotNull(measurement)
        assertEquals(60, measurement.bpm)
        assertEquals(1, measurement.rrIntervalsMs.size)
        assertEquals(1000.0, measurement.rrIntervalsMs[0], 0.001)
    }

    @Test
    fun fractionalRrInterval() {
        // 800 units * 1000 / 1024 = 781.25 ms.
        val measurement = HeartRateParser.parse(byteArrayOf(0x10, 80, 0x20, 0x03))
        requireNotNull(measurement)
        assertEquals(781.25, measurement.rrIntervalsMs.single(), 0.001)
    }

    @Test
    fun twoRrIntervals() {
        // 512 units = 500 ms, 1536 units = 1500 ms.
        val packet = byteArrayOf(0x10, 80, 0x00, 0x02, 0x00, 0x06)
        val measurement = HeartRateParser.parse(packet)
        requireNotNull(measurement)
        assertEquals(2, measurement.rrIntervalsMs.size)
        assertEquals(500.0, measurement.rrIntervalsMs[0], 0.001)
        assertEquals(1500.0, measurement.rrIntervalsMs[1], 0.001)
    }

    @Test
    fun energyExpendedSitsBetweenHeartRateAndRr() {
        // 8-bit + energy + RR. Flags 0x18.
        // bpm 65, energy 15, RR 512 units = 500 ms.
        val packet = byteArrayOf(0x18, 65, 0x0F, 0x00, 0x00, 0x02)
        val measurement = HeartRateParser.parse(packet)
        requireNotNull(measurement)
        assertEquals(65, measurement.bpm)
        assertEquals(15, measurement.energyExpended)
        assertEquals(500.0, measurement.rrIntervalsMs.single(), 0.001)
    }

    @Test
    fun sixteenBitWithEnergyAndRr() {
        // Flags 0x19 = 16-bit | energy | RR.
        // bpm 400 = 0x0190, energy 50 = 0x0032, RR 1024 units = 1000 ms.
        val packet = byteArrayOf(0x19, 0x90.toByte(), 0x01, 0x32, 0x00, 0x00, 0x04)
        val measurement = HeartRateParser.parse(packet)
        requireNotNull(measurement)
        assertEquals(400, measurement.bpm)
        assertEquals(50, measurement.energyExpended)
        assertEquals(1000.0, measurement.rrIntervalsMs.single(), 0.001)
    }

    @Test
    fun polarStylePacketWithContactAndRr() {
        // Flags 0x16: 8-bit heart rate, contact detected (bits 1–2 = 11), RR present.
        // 72 bpm, RR 1024 units.
        val measurement = HeartRateParser.parse(byteArrayOf(0x16, 72, 0x00, 0x04))
        requireNotNull(measurement)
        assertEquals(72, measurement.bpm)
        assertEquals(SensorContact.Detected, measurement.sensorContact)
        assertEquals(1000.0, measurement.rrIntervalsMs.single(), 0.001)
    }

    @Test
    fun sensorContactNotDetected() {
        // Bits 1–2 = 10 → flag 0x04, 90 bpm.
        val measurement = HeartRateParser.parse(byteArrayOf(0x04, 90))
        requireNotNull(measurement)
        assertEquals(90, measurement.bpm)
        assertEquals(SensorContact.NotDetected, measurement.sensorContact)
    }

    @Test
    fun sensorContactDetectedWithoutRr() {
        val measurement = HeartRateParser.parse(byteArrayOf(0x06, 88))
        requireNotNull(measurement)
        assertEquals(SensorContact.Detected, measurement.sensorContact)
        assertTrue(measurement.rrIntervalsMs.isEmpty())
    }

    @Test
    fun emptyPacketIsRejected() {
        assertNull(HeartRateParser.parse(byteArrayOf()))
    }

    @Test
    fun flagsAloneAreRejected() {
        assertNull(HeartRateParser.parse(byteArrayOf(0x00)))
    }

    @Test
    fun truncatedSixteenBitIsRejected() {
        assertNull(HeartRateParser.parse(byteArrayOf(0x01, 0x2C)))
    }

    @Test
    fun truncatedEnergyIsRejected() {
        assertNull(HeartRateParser.parse(byteArrayOf(0x08, 70, 0x01)))
    }

    @Test
    fun rrFlagWithNoIntervalsIsAccepted() {
        val measurement = HeartRateParser.parse(byteArrayOf(0x10, 60))
        requireNotNull(measurement)
        assertEquals(60, measurement.bpm)
        assertTrue(measurement.rrIntervalsMs.isEmpty())
    }

    @Test
    fun bpmAboveTheSaneRangeIsClamped() {
        // 1000 = 0x03E8, little-endian. Above MAX_BPM.
        val measurement = HeartRateParser.parse(byteArrayOf(0x01, 0xE8.toByte(), 0x03))
        requireNotNull(measurement)
        assertEquals(HeartRateParser.MAX_BPM, measurement.bpm)
    }

    @Test
    fun oddTrailingRrByteIsRejected() {
        assertNull(HeartRateParser.parse(byteArrayOf(0x10, 60, 0x00, 0x04, 0x01)))
    }
}
