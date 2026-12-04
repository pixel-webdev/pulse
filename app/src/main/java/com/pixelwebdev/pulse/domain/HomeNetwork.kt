package com.pixelwebdev.pulse.domain

/**
 * A NAS transfer is allowed only when the phone is on the saved home Wi-Fi:
 * the same SSID, the same BSSID, and an IPv4 address inside the saved subnet.
 */
data class HomeWifi(
    val ssid: String,
    val bssid: String,
    val cidr: String,
)

data class WifiSnapshot(
    val ssid: String,
    val bssid: String,
    val ipv4: String,
    val prefixLength: Int,
)

enum class HomeDecision {
    ALLOW,
    NOT_CONFIGURED,
    NOT_HOME,
}

object HomeNetwork {
    fun normalizeSsid(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.equals("<unknown ssid>", ignoreCase = true)) return ""
        return trimmed.removePrefix("\"").removeSuffix("\"")
    }

    fun normalizeBssid(raw: String): String =
        raw.trim().lowercase().replace('-', ':')

    fun networkCidr(ipv4: String, prefixLength: Int): String? {
        if (prefixLength !in 0..32) return null
        val bits = ipv4Bits(ipv4) ?: return null
        val mask = mask(prefixLength)
        return "${formatIpv4(bits and mask)}/$prefixLength"
    }

    fun allows(saved: HomeWifi?, current: WifiSnapshot?): HomeDecision {
        if (saved == null || saved.ssid.isBlank() || saved.bssid.isBlank() || saved.cidr.isBlank()) {
            return HomeDecision.NOT_CONFIGURED
        }
        if (current == null || current.ssid.isBlank() || current.bssid.isBlank()) return HomeDecision.NOT_HOME
        val sameSsid = current.ssid == saved.ssid
        val sameBssid = current.bssid == saved.bssid
        val sameSubnet = ipInCidr(current.ipv4, saved.cidr)
        return if (sameSsid && sameBssid && sameSubnet) HomeDecision.ALLOW else HomeDecision.NOT_HOME
    }

    fun ipInCidr(ipv4: String, cidr: String): Boolean {
        val slash = cidr.lastIndexOf('/')
        if (slash <= 0 || slash == cidr.lastIndex) return false
        val prefix = cidr.substring(slash + 1).toIntOrNull() ?: return false
        if (prefix !in 0..32) return false
        val ip = ipv4Bits(ipv4) ?: return false
        val network = ipv4Bits(cidr.substring(0, slash)) ?: return false
        val bits = mask(prefix)
        return (ip and bits) == (network and bits)
    }

    private fun mask(prefixLength: Int): UInt =
        if (prefixLength == 0) 0u else 0xFFFFFFFFu shl (32 - prefixLength)

    private fun ipv4Bits(text: String): UInt? {
        val parts = text.split('.')
        if (parts.size != 4) return null
        var bits = 0u
        parts.forEach { part ->
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            bits = (bits shl 8) or value.toUInt()
        }
        return bits
    }

    private fun formatIpv4(bits: UInt): String =
        listOf(24, 16, 8, 0).joinToString(".") { shift -> ((bits shr shift) and 0xFFu).toString() }
}
