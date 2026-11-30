package com.pixelwebdev.pulse.domain

/**
 * A parsed Heart Rate Measurement (Bluetooth SIG characteristic 0x2A37).
 *
 * [rrIntervalsMs] are the RR intervals carried in this packet, converted from
 * the spec's 1/1024-second units into milliseconds. Empty when the strap did
 * not set the RR-interval flag.
 */
data class HeartRateMeasurement(
    val bpm: Int,
    val energyExpended: Int?,
    val rrIntervalsMs: List<Double>,
    val sensorContact: SensorContact,
)

enum class SensorContact {
    /** Flags bits 1–2 were 00 or 01: the sensor does not report contact. */
    Unsupported,

    /** Flags bits 1–2 were 10: contact is supported and not detected. */
    NotDetected,

    /** Flags bits 1–2 were 11: contact is supported and detected. */
    Detected,
}
