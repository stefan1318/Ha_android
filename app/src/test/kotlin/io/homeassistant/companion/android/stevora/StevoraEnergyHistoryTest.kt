package io.homeassistant.companion.android.stevora

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StevoraEnergyHistoryTest {
    @Test
    fun `Given mixed recorded units and invalid rows then normalize comparable samples in time order`() {
        val records = Json.parseToJsonElement(
            """[
                {"s":"1500","lu":1700000002,"a":{"unit_of_measurement":"Wh"}},
                {"state":"-0.1","last_updated":"2023-11-14T22:13:20Z","attributes":{"unit_of_measurement":"kWh"}},
                {"s":"unavailable","lu":1700000001,"a":{"unit_of_measurement":"Wh"}},
                {"s":"2","lu":1700000001,"a":{"unit_of_measurement":"kW"}},
                {"s":"2","lu":1700000001}
            ]""",
        ).jsonArray

        assertEquals(listOf(-0.1, 1.5), stevoraEnergySamples(records, "kWh").map { it.reading.value })
        assertEquals(StevoraEnergyReading(-0.75, "kW"), stevoraEnergyReading("-750", "W"))
        assertNull(stevoraEnergyReading("Infinity", "W"))
    }
}
