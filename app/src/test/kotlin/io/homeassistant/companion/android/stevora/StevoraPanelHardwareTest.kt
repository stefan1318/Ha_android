package io.homeassistant.companion.android.stevora

import android.media.AudioDeviceInfo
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
}
