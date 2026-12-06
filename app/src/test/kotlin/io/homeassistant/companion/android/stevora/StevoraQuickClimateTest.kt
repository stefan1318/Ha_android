package io.homeassistant.companion.android.stevora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StevoraQuickClimateTest {
    private fun action(
        confirmed: Boolean = false,
        min: Double = 16.0,
        max: Double = 30.0,
        step: Double = 1.0,
        type: String = "number",
    ) = StevoraAdaptiveAction(
        capabilityId = "registry:climate.test",
        id = "temperature",
        label = "Set temperature",
        confirmationRequired = confirmed,
        parameters = mapOf("temperature" to StevoraAdaptiveParameter(
            type = type, options = emptyList(), min = min, max = max, step = step,
        )),
    )

    @Test fun directOnOffRequiresARealServerApprovedCapability() {
        val directOn = StevoraAdaptiveAction("registry:switch.lamp", "turn_on", "On", false, emptyMap())
        val directOff = directOn.copy(id = "turn_off", label = "Off")
        val confirmed = directOff.copy(confirmationRequired = true)
        val parameterized = directOn.copy(parameters = mapOf(
            "effect" to StevoraAdaptiveParameter("enum", listOf("rainbow"), Double.NaN, Double.NaN),
        ))
        assertEquals(directOn, stevoraDirectPowerAction("switch", "off", listOf(directOn, directOff)))
        assertEquals(directOff, stevoraDirectPowerAction("climate", "heat", listOf(directOff)))
        assertEquals(directOff, stevoraDirectPowerAction("fan", "on", listOf(directOff)))
        assertNull(stevoraDirectPowerAction("switch", "on", listOf(confirmed)))
        assertNull(stevoraDirectPowerAction("switch", "off", listOf(parameterized)))
        assertNull(stevoraDirectPowerAction("lock", "locked", listOf(directOn)))
        assertNull(stevoraDirectPowerAction("climate", "unavailable", listOf(directOn)))
        assertNull(stevoraDirectPowerAction("climate", "off", emptyList()))
    }

    @Test fun stepsOneDegreeWithLiveCapabilities() {
        val state = mapOf<String, Any?>("temperature" to 22, "min_temp" to 16, "max_temp" to 30)
        assertEquals(21.0, stevoraQuickClimateTarget(state, action(), -1))
        assertEquals(23.0, stevoraQuickClimateTarget(state, action(), 1))
    }

    @Test fun respectsBoundsAndReportedStep() {
        val state = mapOf<String, Any?>(
            "temperature" to 25.5, "min_temp" to 16.0, "max_temp" to 26.0, "target_temp_step" to 0.5,
        )
        val target = action(step = Double.NaN)
        assertEquals(25.0, stevoraQuickClimateTarget(state, target, -1))
        assertEquals(26.0, stevoraQuickClimateTarget(state, target, 1))
        assertNull(stevoraQuickClimateTarget(state + ("temperature" to 26.0), target, 1))
    }

    @Test fun confirmationRequiredMissingOrUntrustedCapabilityNeverCreatesQuickCommand() {
        val attrs = mapOf<String, Any?>("temperature" to 22.0)
        assertNull(stevoraQuickClimateTarget(attrs, action(confirmed = true), 1))
        assertNull(stevoraQuickClimateTarget(attrs, null, 1))
        assertNull(stevoraQuickClimateTarget(attrs, action(min = 40.0, max = 10.0), -1))
        assertNull(stevoraQuickClimateTarget(attrs, action(), 0))
        assertNull(stevoraQuickClimateTarget(mapOf("temperature" to Double.NaN), action(), 1))
    }

    @Test fun integerServiceParameterUsesAnIntegerNumber() {
        val value = stevoraQuickClimateTarget(mapOf("temperature" to 21), action(type = "integer"), 1)
        assertEquals(22, value)
    }
}
