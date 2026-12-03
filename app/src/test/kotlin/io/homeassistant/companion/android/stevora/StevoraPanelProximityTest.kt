package io.homeassistant.companion.android.stevora

import io.homeassistant.companion.android.stevora.StevoraPanelProximity.Transition
import org.junit.Assert.assertEquals
import org.junit.Test

class StevoraPanelProximityTest {
    @Test
    fun absentAndInvalidSensorsNeverWakeThePanel() {
        for (range in listOf(0f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertEquals(Transition.UNCHANGED, StevoraPanelProximity(range).observe(0f))
        }
    }

    @Test
    fun binarySensorRetainsTouchFallbackOnInvalidReadings() {
        val detector = StevoraPanelProximity(2f)
        assertEquals(Transition.ENTERED, detector.observe(0f))
        assertEquals(Transition.UNCHANGED, detector.observe(0f))
        assertEquals(Transition.LEFT, detector.observe(null))
        assertEquals(Transition.UNCHANGED, detector.observe(2f))
    }

    @Test
    fun distanceJitterBetweenThresholdsDoesNotTriggerRepeatedWake() {
        val detector = StevoraPanelProximity(10f)
        assertEquals(Transition.UNCHANGED, detector.observe(4.5f))
        assertEquals(Transition.ENTERED, detector.observe(3.9f))
        assertEquals(Transition.UNCHANGED, detector.observe(4.8f))
        assertEquals(Transition.LEFT, detector.observe(5.1f))
        assertEquals(Transition.UNCHANGED, detector.observe(4.6f))
    }
}
