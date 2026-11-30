package com.pixelwebdev.pulse.data.ble

import java.util.UUID

object BleIds {
    val heartRateService: UUID = uuid16(0x180D)
    val heartRateMeasurement: UUID = uuid16(0x2A37)
    val batteryService: UUID = uuid16(0x180F)
    val batteryLevel: UUID = uuid16(0x2A19)
    val clientCharacteristicConfig: UUID = uuid16(0x2902)

    private fun uuid16(short: Int): UUID =
        UUID.fromString("0000%04x-0000-1000-8000-00805f9b34fb".format(short))
}
