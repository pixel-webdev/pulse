package com.pixelwebdev.pulse.data.drive

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.pixelwebdev.pulse.data.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Unmetered Wi-Fi only, not a saved Wi-Fi name. Cellular does not count. */
class DriveNetworkWatcher(
    context: Context,
    private val settings: SettingsStore,
    private val scheduler: DriveScheduler,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun start() {
        val manager = appContext.getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            .build()
        manager.registerNetworkCallback(
            request,
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scope.launch {
                        val prefs = settings.current()
                        if (prefs.driveEnabled && prefs.driveUrl.isNotBlank()) scheduler.enqueueNow(force = false)
                    }
                }
            },
        )
    }
}
