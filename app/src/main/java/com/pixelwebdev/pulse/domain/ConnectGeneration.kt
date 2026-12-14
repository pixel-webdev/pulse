package com.pixelwebdev.pulse.domain

/**
 * Counts connection attempts. A delayed retry captures [current] when it is
 * scheduled and runs only if [isCurrent] is still true, so a retry that was
 * scheduled before a new connect, a disconnect, or a successful link is dropped.
 * Used on the Bluetooth handler thread only.
 */
class ConnectGeneration {
    private var value = 0

    val current: Int get() = value

    /** A new attempt, a disconnect, or a connected link: older retries are now stale. */
    fun bump(): Int {
        value += 1
        return value
    }

    fun isCurrent(captured: Int): Boolean = captured == value
}
