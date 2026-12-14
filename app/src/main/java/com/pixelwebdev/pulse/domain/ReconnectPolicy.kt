package com.pixelwebdev.pulse.domain

/**
 * When the app may reopen the saved strap on its own, for example after Bluetooth
 * comes back on. A user stop (all-day logging stopped, or a disconnect) and the
 * Auto-reconnect setting both prevent it.
 */
object ReconnectPolicy {
    fun mayAutoReconnect(
        stoppedByUser: Boolean,
        autoReconnectSetting: Boolean,
        savedAddress: String?,
        permissionsGranted: Boolean,
    ): Boolean = !stoppedByUser && autoReconnectSetting && savedAddress != null && permissionsGranted
}
