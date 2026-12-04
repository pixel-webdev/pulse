package com.pixelwebdev.pulse

import com.pixelwebdev.pulse.domain.CaptureNames
import com.pixelwebdev.pulse.domain.CsvSafety
import com.pixelwebdev.pulse.domain.HomeDecision
import com.pixelwebdev.pulse.domain.HomeNetwork
import com.pixelwebdev.pulse.domain.HomeWifi
import com.pixelwebdev.pulse.domain.NasUpload
import com.pixelwebdev.pulse.domain.WifiSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SecurityFixesTest {
    private val home = HomeWifi(ssid = "Home", bssid = "02:00:00:00:00:11", cidr = "10.1.2.0/24")

    private fun here(
        ssid: String = "Home",
        bssid: String = "02:00:00:00:00:11",
        ip: String = "10.1.2.15",
    ) = WifiSnapshot(ssid, bssid, ip, 24)

    @Test
    fun homeNetworkAllowsOnlyTheSavedSsidBssidAndSubnet() {
        assertEquals(HomeDecision.ALLOW, HomeNetwork.allows(home, here()))
        assertEquals(HomeDecision.NOT_HOME, HomeNetwork.allows(home, here(ssid = "Cafe")))
        assertEquals(HomeDecision.NOT_HOME, HomeNetwork.allows(home, here(bssid = "02:00:00:00:00:22")))
        assertEquals(HomeDecision.NOT_HOME, HomeNetwork.allows(home, here(ip = "10.9.9.4")))
        assertEquals(HomeDecision.NOT_CONFIGURED, HomeNetwork.allows(null, here()))
        assertEquals(HomeDecision.NOT_HOME, HomeNetwork.allows(home, null))
    }

    @Test
    fun subnetIsDerivedFromTheLiveAddress() {
        assertEquals("10.1.2.0/24", HomeNetwork.networkCidr("10.1.2.15", 24))
        assertEquals(true, HomeNetwork.ipInCidr("10.1.2.200", "10.1.2.0/24"))
        assertEquals(false, HomeNetwork.ipInCidr("10.1.3.1", "10.1.2.0/24"))
    }

    @Test
    fun ssidAndBssidNormalizeBeforeCompare() {
        val saved = home.copy(ssid = HomeNetwork.normalizeSsid("\"Home\""), bssid = HomeNetwork.normalizeBssid("02-00-00-00-00-11"))
        val current = here(ssid = HomeNetwork.normalizeSsid("\"Home\""), bssid = HomeNetwork.normalizeBssid("02-00-00-00-00-11"))
        assertEquals(HomeDecision.ALLOW, HomeNetwork.allows(saved, current))
        assertEquals("", HomeNetwork.normalizeSsid("<unknown ssid>"))
    }

    @Test
    fun csvQuotesStripsBreaksAndNeutralizesFormulas() {
        assertEquals("\"Polar H10\"", CsvSafety.field("Polar H10"))
        assertEquals("\"line break\"", CsvSafety.field("line\r\nbreak"))
        assertEquals("\"\"\"=cmd\"", CsvSafety.field("\"=cmd"))
        assertEquals("\"'=1+1\"", CsvSafety.field("=1+1"))
        assertEquals("\"'+1\"", CsvSafety.field("+1"))
        assertEquals("\"'-1\"", CsvSafety.field("-1"))
        assertEquals("\"'@sum\"", CsvSafety.field("@sum"))
    }

    @Test
    fun nasFolderRejectsTraversalAndAbsolutePaths() {
        assertNull(NasUpload.folderError("Tech/Logs"))
        assertNull(NasUpload.folderError(""))
        assertEquals("Folder cannot contain ..", NasUpload.folderError("Tech/../Secret"))
        assertEquals("Folder must be a relative path", NasUpload.folderError("/absolute"))
        assertEquals("Folder must be a relative path", NasUpload.folderError("\\absolute"))
        assertEquals("Folder must be a relative path", NasUpload.folderError("C:logs"))
    }

    @Test
    fun captureNameRejectsTraversal() {
        assertEquals("live", CaptureNames.safe("live"))
        assertNull(CaptureNames.safe("../etc/passwd"))
        assertNull(CaptureNames.safe("/tmp/live"))
        assertNull(CaptureNames.safe("live.png/../x"))
        assertNull(CaptureNames.safe("a b"))
        assertNull(CaptureNames.safe(""))
    }
}
