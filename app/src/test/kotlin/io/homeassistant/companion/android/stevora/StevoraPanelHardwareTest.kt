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
    fun maintenancePinUsesAnExponentialButBoundedDelay() {
        assertEquals(2L, StevoraPanelPin.retryDelaySeconds(1))
        assertEquals(32L, StevoraPanelPin.retryDelaySeconds(5))
        assertEquals(600L, StevoraPanelPin.retryDelaySeconds(999))
    }
}
