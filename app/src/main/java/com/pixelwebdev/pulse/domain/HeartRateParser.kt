package com.pixelwebdev.pulse.domain

/**
 * Parses the Bluetooth Heart Rate Measurement characteristic (UUID 0x2A37).
 *
 * Layout, from the Heart Rate Service specification:
 * - Byte 0, flags.
 *   Bit 0: 0 = heart rate is UINT8, 1 = heart rate is UINT16 (little-endian).
 *   Bits 1–2: sensor contact (00/01 unsupported, 10 not detected, 11 detected).
 *   Bit 3: energy expended UINT16 follows the heart rate.
 *   Bit 4: one or more RR-interval UINT16 values follow, in 1/1024 second units.
 * - Heart rate value.
 * - Energy expended, if the flag is set.
 * - RR intervals, if the flag is set.
 *
 * Returns null when the packet is shorter than the flags claim. Trailing bytes
 * past a well-formed packet with the RR flag clear are ignored.
 */
object HeartRateParser {
    /** Readings above this are clamped. 400 is the highest value the 16-bit tests use. */
    const val MAX_BPM = 400

    fun parse(packet: ByteArray): HeartRateMeasurement? {
        if (packet.isEmpty()) return null

        val flags = packet.u8(0)
        val heartRateIs16Bit = flags and 0x01 != 0
        val contactBits = (flags shr 1) and 0x03
        val hasEnergy = flags and 0x08 != 0
        val hasRr = flags and 0x10 != 0

        var index = 1
        if (packet.size < index + if (heartRateIs16Bit) 2 else 1) return null
        val rawBpm = if (heartRateIs16Bit) {
            val value = packet.u16le(index)
            index += 2
            value
        } else {
            val value = packet.u8(index)
            index += 1
            value
        }

        val energy = if (hasEnergy) {
            if (packet.size < index + 2) return null
            val value = packet.u16le(index)
            index += 2
            value
        } else {
            null
        }

        val rrIntervals = mutableListOf<Double>()
        if (hasRr) {
            val remaining = packet.size - index
            // A set RR flag with zero following bytes is an empty list, not a truncated packet.
            if (remaining % 2 != 0) return null
            while (index + 1 < packet.size) {
                val units = packet.u16le(index)
                index += 2
                rrIntervals += units * 1000.0 / 1024.0
            }
        }

        val contact = when (contactBits) {
            2 -> SensorContact.NotDetected
            3 -> SensorContact.Detected
            else -> SensorContact.Unsupported
        }

        return HeartRateMeasurement(
            bpm = rawBpm.coerceIn(0, MAX_BPM),
            energyExpended = energy,
            rrIntervalsMs = rrIntervals,
            sensorContact = contact,
        )
    }

    private fun ByteArray.u8(index: Int): Int = this[index].toInt() and 0xFF

    private fun ByteArray.u16le(index: Int): Int = u8(index) or (u8(index + 1) shl 8)
}
