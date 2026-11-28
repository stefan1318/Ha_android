package io.homeassistant.companion.android.stevora

import org.junit.Assert.assertEquals
import org.junit.Test

class StevoraLiveDeviceIconTest {
    @Test
    fun reflectsReportedDeviceActivity() {
        assertEquals(StevoraIconActivity.SPINNING, stevoraIconActivity("fan", "fans", "on", null))
        assertEquals(StevoraIconActivity.INACTIVE, stevoraIconActivity("fan", "fans", "off", null))
        assertEquals(StevoraIconActivity.LIT, stevoraIconActivity("switch", "lighting", "on", null))
        assertEquals(StevoraIconActivity.HEATING, stevoraIconActivity("climate", "climate", "heat", "heating"))
        assertEquals(StevoraIconActivity.INACTIVE, stevoraIconActivity("climate", "climate", "heat", "idle"))
        assertEquals(StevoraIconActivity.COOLING, stevoraIconActivity("climate", "climate", "auto", "cooling"))
        assertEquals(StevoraIconActivity.MOVING, stevoraIconActivity("cover", "covers", "opening", null))
        assertEquals(StevoraIconActivity.ACTIVE, stevoraIconActivity("media_player", "media", "playing", null))
        assertEquals(StevoraIconActivity.ACTIVE, stevoraIconActivity("lock", "locks", "unlocked", null))
        assertEquals(StevoraIconActivity.OBSERVING, stevoraIconActivity("sensor", "sensors", "23.4", null))
        assertEquals(StevoraIconActivity.OFFLINE, stevoraIconActivity("light", "lighting", "unavailable", null))
    }
}
