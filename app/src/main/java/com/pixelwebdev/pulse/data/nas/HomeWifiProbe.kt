package com.pixelwebdev.pulse.data.nas

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import com.pixelwebdev.pulse.data.settings.SettingsStore
import com.pixelwebdev.pulse.domain.HomeDecision
import com.pixelwebdev.pulse.domain.HomeNetwork
import com.pixelwebdev.pulse.domain.HomeWifi
import com.pixelwebdev.pulse.domain.WifiSnapshot
import java.net.Inet4Address

fun interface HomeGate {
    suspend fun decision(): HomeDecision
}

class HomeWifiProbe(
    context: Context,
    private val settings: SettingsStore,
) : HomeGate {
    private val appContext = context.applicationContext

    override suspend fun decision(): HomeDecision {
        val prefs = settings.current()
        val saved = HomeWifi(prefs.nasHomeSsid, prefs.nasHomeBssid, prefs.nasHomeCidr)
        return HomeNetwork.allows(saved, capture())
    }

    fun capture(): WifiSnapshot? {
        val connectivity = appContext.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = connectivity.activeNetwork ?: return null
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return null
        if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return null
        val wifi = wifiInfo(capabilities) ?: return null
        val ssid = HomeNetwork.normalizeSsid(wifi.ssid ?: return null)
        val bssid = HomeNetwork.normalizeBssid(wifi.bssid ?: return null)
        if (ssid.isEmpty() || bssid.isEmpty() || bssid == UNKNOWN_BSSID) return null
        val link = connectivity.getLinkProperties(network) ?: return null
        val address = link.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return null
        val ipv4 = (address.address as Inet4Address).hostAddress ?: return null
        return WifiSnapshot(ssid, bssid, ipv4, address.prefixLength)
    }

    private fun wifiInfo(capabilities: NetworkCapabilities): WifiInfo? {
        val fromCaps = capabilities.transportInfo as? WifiInfo
        if (fromCaps != null) return fromCaps
        @Suppress("DEPRECATION")
        return appContext.getSystemService(WifiManager::class.java)?.connectionInfo
    }

    private companion object {
        const val UNKNOWN_BSSID = "02:00:00:00:00:00"
    }
}
