package cz.rabbithollow.aircrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceClassifierTest {
    @Test
    fun printerServiceIsClassifiedFromDnsSdEvidence() {
        val result = DeviceClassifier.classify(null, emptyList(), listOf("_ipp._tcp"))
        assertEquals("Tiskárna", result.category)
        assertTrue(result.evidence.any { it.contains("DNS-SD") })
    }

    @Test
    fun googleCastIsNotClaimedToBeAConfirmedPhoneOrModel() {
        val result = DeviceClassifier.classify(null, emptyList(), listOf("_googlecast._tcp"))
        assertEquals("Cast / multimediální zařízení", result.category)
        assertEquals("Možný Google", result.vendor)
        assertEquals("Střední", result.confidence)
    }

    @Test
    fun adbPortIsOnlyAWeakAndroidClue() {
        val result = DeviceClassifier.classify(null, listOf(5555))
        assertEquals("Možné Android zařízení", result.category)
        assertEquals("Nízká", result.confidence)
    }

    @Test
    fun hostnameCanIndicateMobileDeviceWithoutInventingModel() {
        val result = DeviceClassifier.classify("pixel-phone", emptyList())
        assertEquals("Mobilní zařízení", result.category)
        assertEquals("Model nelze z hostname potvrdit", result.model)
    }

    @Test
    fun unknownHostRemainsUnknown() {
        val result = DeviceClassifier.classify(null, emptyList())
        assertEquals("Neznámé zařízení", result.category)
        assertEquals("Nedostatečná", result.confidence)
    }
}
