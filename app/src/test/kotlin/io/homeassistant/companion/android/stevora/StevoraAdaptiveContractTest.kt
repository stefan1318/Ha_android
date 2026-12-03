package io.homeassistant.companion.android.stevora

import android.app.Application
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class StevoraAdaptiveContractTest {
    @Test
    fun advancedBacklightsRequireAnAssociatedPrimaryInTheSameArea() {
        val primary = StevoraDevicePresentation("lighting", null, null, "device:1", "room-a", false)
        val child = primary.copy(advancedBacklight = true)
        val devices = StevoraDeviceCatalog(
            mapOf(
                "light.primary" to primary,
                "light.missing_device" to primary.copy(deviceId = null, advancedBacklight = true),
                "light.wrong_room" to child.copy(areaId = "room-b"),
                "light.backlight" to child,
            ),
            emptyMap(),
            emptyMap(),
        )
        assertEquals(listOf("light.backlight"), devices.advancedBacklightsFor("light.primary", "room-a"))
        assertTrue(devices.advancedBacklightsFor("light.primary", "room-b").isEmpty())
        assertTrue(devices.advancedBacklightsFor("light.backlight", "room-a").isEmpty())
    }

    @Test
    fun coolingRangePreservesHalfStepsAndTemperatureScale() {
        val attributes = mapOf(
            "temperature" to 30.5, "min_temp" to 16, "max_temp" to 88,
            "target_temp_step" to 0.5, "hvac_modes" to listOf("cool", "off"),
        )
        val range = requireNotNull(stevoraTemperatureRange(attributes, "°C"))
        assertEquals(31.0, range.max, 0.0)
        assertEquals(30.0, requireNotNull(range.lower), 0.0)
        assertEquals(31.0, requireNotNull(range.higher), 0.0)
        assertNull(stevoraTemperatureRange(attributes + ("temperature" to 31), "°C")?.higher)
        assertEquals(88.0, requireNotNull(stevoraTemperatureRange(attributes, "°F")).max, 0.0)
    }

    @Test
    fun sharedFixturePreservesScopeAndTypedActions() {
        val fixturePath = System.getenv("STEVORA_ADAPTIVE_FIXTURE")
        assumeNotNull(fixturePath)
        val fixture = File(requireNotNull(fixturePath)).readText()
        val actions = requireNotNull(parseStevoraAdaptiveActions(fixture, "fixture-home-a", "bg"))

        val presentation = requireNotNull(parseStevoraDeviceCatalog(fixture, "fixture-home-a", "bg"))
        assertEquals("climate", presentation.devices.getValue("climate.fixture").category)
        assertNull(parseStevoraDeviceCatalog(fixture, "fixture-home-b", "bg"))

        val mode = actions.getValue("climate.fixture").first { it.id == "hvac_mode" }
        assertEquals("registry:air", mode.capabilityId)
        assertEquals("Режим", mode.label)
        assertTrue(mode.confirmationRequired)
        val field = mode.parameters.getValue("hvac_mode")
        assertEquals("heat", field.parse("heat"))
        assertNull(field.parse("unsupported"))
        assertTrue(actions.getValue("sensor.fixture").isEmpty())

        assertNull(parseStevoraAdaptiveActions(fixture, "fixture-home-b", "bg"))
        val future = JSONObject(fixture).put("schema_version", 2).toString()
        assertNull(parseStevoraAdaptiveActions(future, "fixture-home-a", "bg"))
        val experience = JSONObject(future).put(
            "navigation",
            JSONArray(
                """
                [
                  {"template":"capability_grid","category":"energy","labels":{"bg":"Енергия"}},
                  {"template":"future","category":"unknown","labels":{"bg":"Unknown"}}
                ]
                """.trimIndent(),
            ),
        ).toString()
        val withClimate = JSONObject(experience).put(
            "climate",
            JSONArray(
                """
                [{
                  "category":"climate","system_capability_ids":[],
                  "zones":[{"area_id":"workroom","controller_id":"registry:air","observation_ids":["unknown"]}]
                }]
                """.trimIndent(),
            ),
        ).toString()
        val groups = requireNotNull(parseStevoraDeviceCatalog(withClimate, "fixture-home-a", "bg")).climateGroups
        assertEquals(listOf(StevoraClimateGroup("workroom", setOf("climate.fixture"))), groups["climate"])
        val pages = requireNotNull(parseStevoraDeviceCatalog(experience, "fixture-home-a", "bg"))
        assertEquals(mapOf("energy" to "Енергия"), pages.categories)
        assertNull(parseStevoraAdaptiveActions(experience, "fixture-home-b", "bg"))
    }

    @Test
    fun sharedExperienceFixtureKeepsIssuedCapabilitiesScoped() {
        val path = System.getenv("STEVORA_EXPERIENCE_FIXTURE")
        assumeNotNull(path)
        val snapshot = File(requireNotNull(path)).readText()
        val decoded = requireNotNull(parseStevoraDeviceCatalog(snapshot, "fixture-home-a", "en"))
        assertTrue("energy" in decoded.categories)
        assertEquals(setOf("climate.fixture"), decoded.climateGroups.getValue("climate").single().entityIds)
        assertNull(parseStevoraDeviceCatalog(snapshot, "fixture-home-b", "en"))
    }
}
