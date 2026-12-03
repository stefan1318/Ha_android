package io.homeassistant.companion.android.stevora

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StevoraPanelHardwareTest {
    @Test
    fun usbInputAndOutputAreDetectedIndependently() {
        val routes = StevoraAudioRoutes(listOf(AudioDeviceInfo.TYPE_USB_HEADSET), listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertTrue(routes.usbInput)
        assertFalse(routes.usbOutput)
    }

    @Test
    fun missingRoutesAndUnknownTypesDoNotAdvertiseUsb() {
        val routes = StevoraAudioRoutes(emptyList(), listOf(Int.MAX_VALUE))
        assertFalse(routes.usbInput)
        assertFalse(routes.usbOutput)
    }

    @Test
    fun usbAttachmentDoesNotGrantAccess() {
        assertEquals(StevoraPeripheralAccess.UNAVAILABLE, detectedPeripheralAccess(0, 0))
        assertEquals(StevoraPeripheralAccess.PERMISSION_REQUIRED, detectedPeripheralAccess(2, 0))
        assertEquals(StevoraPeripheralAccess.ACCESSIBLE, detectedPeripheralAccess(2, 1))
    }

    @Test
    fun oemFallbackNeverInfersLedSerialOrPoeFromGenericAndroidHardware() {
        assertTrue(detectOemFeatures(emptyList()).values.all { it == StevoraOemAccess.SDK_REQUIRED })
        val broken = StevoraOemAdapter { error("SDK unavailable") }
        val vendor = StevoraOemAdapter { feature ->
            when (feature) {
                StevoraOemFeature.LED -> StevoraOemAccess.ACCESSIBLE
                StevoraOemFeature.RS485 -> StevoraOemAccess.PERMISSION_REQUIRED
                StevoraOemFeature.POE -> StevoraOemAccess.UNAVAILABLE
                StevoraOemFeature.DSP -> StevoraOemAccess.SDK_REQUIRED
            }
        }
        val report = detectOemFeatures(listOf(broken, vendor))
        assertEquals(StevoraOemAccess.ACCESSIBLE, report[StevoraOemFeature.LED])
        assertEquals(StevoraOemAccess.PERMISSION_REQUIRED, report[StevoraOemFeature.RS485])
        assertEquals(StevoraOemAccess.UNAVAILABLE, report[StevoraOemFeature.POE])
        assertEquals(StevoraOemAccess.SDK_REQUIRED, report[StevoraOemFeature.DSP])
    }

    @Test
    fun maintenancePinUsesAnExponentialButBoundedDelay() {
        assertEquals(2L, StevoraPanelPin.retryDelaySeconds(1))
        assertEquals(32L, StevoraPanelPin.retryDelaySeconds(5))
        assertEquals(600L, StevoraPanelPin.retryDelaySeconds(999))
    }
}
