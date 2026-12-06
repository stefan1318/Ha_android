package io.homeassistant.companion.android.stevora

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class StevoraAdaptiveParameter(
    val type: String,
    val options: List<String>,
    val min: Double,
    val max: Double,
    val step: Double = Double.NaN,
) {
    fun parse(value: String?): Any? = when (type) {
        "enum" -> value?.takeIf { it in options }
        "integer" -> value?.toIntOrNull()?.takeIf { it.toDouble() in min..max }
        "number" -> value?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it.isFinite() && it in min..max }
        else -> null
    }
}

internal data class StevoraAdaptiveAction(
    val capabilityId: String,
    val id: String,
    val label: String,
    val confirmationRequired: Boolean,
    val parameters: Map<String, StevoraAdaptiveParameter>,
)

private const val LEGACY_CATALOG_VERSION = 1
private const val EXPERIENCE_VERSION = 2
private const val CAPABILITY_GRID = "capability_grid"

private fun JSONObject.matchesCatalog(installationId: String): Boolean {
    if (installationId.isBlank() || optString("installation_id") != installationId) return false
    return when (optInt("schema_version")) {
        LEGACY_CATALOG_VERSION -> true
        EXPERIENCE_VERSION -> optJSONArray("navigation") != null
        else -> false
    }
}

internal fun parseStevoraAdaptiveActions(
    payload: String?,
    installationId: String,
    language: String,
): Map<String, List<StevoraAdaptiveAction>>? {
    if (payload == null) return null
    return try {
        val catalog = JSONObject(payload)
        if (!catalog.matchesCatalog(installationId)) return null
        val capabilities = catalog.getJSONArray("capabilities")
        buildMap {
            for (index in 0 until capabilities.length()) {
                val capability = capabilities.getJSONObject(index)
                val actions = capability.getJSONArray("actions")
                val capabilityId = capability.getString("id")
                put(
                    capability.getString("entity_id"),
                    List(actions.length()) { i ->
                        val action = actions.getJSONObject(i)
                        val id = action.getString("id")
                        val parameters = action.getJSONObject("parameters")
                        StevoraAdaptiveAction(
                            capabilityId,
                            id,
                            action.optJSONObject("labels")?.optString(language)?.takeIf(String::isNotBlank) ?: id,
                            action.getBoolean("confirmation_required"),
                            parameters.keys().asSequence().associateWith { name ->
                                val parameter = parameters.getJSONObject(name)
                                val options = parameter.optJSONArray("options")
                                StevoraAdaptiveParameter(
                                    parameter.getString("type"),
                                    options?.let { List(it.length(), it::getString) }.orEmpty(),
                                    parameter.optDouble("min"),
                                    parameter.optDouble("max"),
                                    parameter.optDouble("step"),
                                )
                            },
                        )
                    },
                )
            }
        }
    } catch (_: JSONException) {
        emptyMap()
    }
}

internal data class StevoraDevicePresentation(
    val category: String,
    val name: String?,
    val icon: String?,
    val deviceId: String?,
    val areaId: String?,
    val advancedBacklight: Boolean,
)

internal data class StevoraClimateGroup(val areaId: String?, val entityIds: Set<String>)

private fun parseClimateGroups(catalog: JSONObject, entitiesByCapability: Map<String, String>): Map<String, List<StevoraClimateGroup>> {
    val systems = catalog.optJSONArray("climate") ?: return emptyMap()
    return buildMap<String, MutableList<StevoraClimateGroup>> {
        for (index in 0 until systems.length()) {
            val system = systems.getJSONObject(index)
            val groups = getOrPut(system.getString("category")) { mutableListOf() }
            val equipment = system.getJSONArray("system_capability_ids").entityIds(entitiesByCapability)
            if (equipment.isNotEmpty()) groups.add(StevoraClimateGroup(null, equipment))
            val zones = system.getJSONArray("zones")
            for (zoneIndex in 0 until zones.length()) {
                val zone = zones.getJSONObject(zoneIndex)
                val readings = zone.getJSONArray("observation_ids").entityIds(entitiesByCapability)
                val controller = entitiesByCapability[zone.optString("controller_id")]
                val entityIds = if (controller == null) readings else readings + controller
                if (entityIds.isNotEmpty()) groups.add(StevoraClimateGroup(zone.getString("area_id"), entityIds))
            }
        }
    }
}

private fun JSONArray.entityIds(entitiesByCapability: Map<String, String>): Set<String> = buildSet {
    for (index in 0 until length()) {
        entitiesByCapability[optString(index)]?.let(::add)
    }
}

internal data class StevoraDeviceCatalog(
    val devices: Map<String, StevoraDevicePresentation>,
    val categories: Map<String, String>,
    val climateGroups: Map<String, List<StevoraClimateGroup>>,
) {
    fun advancedBacklightsFor(entityId: String, areaId: String): List<String> {
        val primary = devices[entityId] ?: return emptyList()
        if (primary.advancedBacklight || primary.deviceId == null || primary.areaId != areaId) return emptyList()
        return devices.filterValues { it.advancedBacklight && it.deviceId == primary.deviceId && it.areaId == areaId }
            .keys.toList()
    }
}

internal fun parseStevoraDeviceCatalog(
    payload: String?,
    installationId: String,
    language: String,
): StevoraDeviceCatalog? {
    if (payload == null) return null
    return try {
        val catalog = JSONObject(payload)
        if (!catalog.matchesCatalog(installationId)) return null
        val capabilities = catalog.getJSONArray("capabilities")
        val isExperience = catalog.getInt("schema_version") == EXPERIENCE_VERSION
        val pages = catalog.getJSONArray(if (isExperience) "navigation" else "systems")
        val devices = buildMap {
            for (index in 0 until capabilities.length()) {
                val item = capabilities.getJSONObject(index)
                put(
                    item.getString("entity_id"),
                    StevoraDevicePresentation(
                        item.optJSONObject("classification")?.optString("category") ?: "general",
                        item.optJSONObject("names")?.optString(language)?.takeIf(String::isNotBlank),
                        item.optString("icon").takeIf(String::isNotBlank),
                        item.optString("device_id").takeIf(String::isNotBlank),
                        item.optString("area_id").takeIf(String::isNotBlank),
                        isExperience && item.optString("advanced_child") == "backlight",
                    ),
                )
            }
        }
        val labels = buildMap {
            for (index in 0 until pages.length()) {
                val item = pages.getJSONObject(index)
                if (isExperience && item.optString("template") != CAPABILITY_GRID) continue
                val category = item.getString("category")
                if (category != "general") put(category, item.optJSONObject("labels")?.optString(language) ?: category)
            }
        }
        val entitiesByCapability = buildMap {
            for (index in 0 until capabilities.length()) {
                val item = capabilities.getJSONObject(index)
                put(item.getString("id"), item.getString("entity_id"))
            }
        }
        StevoraDeviceCatalog(devices, labels, parseClimateGroups(catalog, entitiesByCapability))
    } catch (_: JSONException) {
        null
    }
}

internal fun stevoraDeviceGlyph(category: String, icon: String? = null): String {
    val custom = when (icon) {
        "mdi:lightbulb" -> "💡"
        "mdi:led-strip" -> "🌈"
        "mdi:air-conditioner" -> "❄"
        "mdi:fan" -> "🌀"
        "mdi:radiator" -> "♨"
        "mdi:power-plug" -> "🔌"
        "mdi:thermometer" -> "🌡"
        "mdi:water-percent" -> "💧"
        "mdi:lock" -> "🔒"
        "mdi:speaker" -> "🔊"
        "mdi:television" -> "📺"
        "mdi:window-shutter" -> "▤"
        else -> null
    }
    return custom ?: when (category) {
        "lighting", "light" -> "💡"
        "climate" -> "❄"
        "fans", "fan" -> "🌀"
        "media", "media_player" -> "♫"
        "covers", "cover" -> "▤"
        "energy" -> "⚡"
        "water", "irrigation" -> "💧"
        "security", "locks", "lock" -> "🔒"
        "heat_pump" -> "♨"
        "switches", "switch" -> "◉"
        "sensors", "binary_sensors", "sensor", "binary_sensor" -> "◈"
        else -> "▣"
    }
}

@Composable
internal fun StevoraAdaptiveActionControl(
    action: StevoraAdaptiveAction,
    bg: Boolean,
    enabled: Boolean,
    reported: Map<String, String> = emptyMap(),
    powerOn: Boolean? = null,
    submit: (Map<String, Any>, Boolean) -> Unit,
) {
    var values by remember(action) { mutableStateOf(emptyMap<String, String>()) }
    var confirming by remember(action) { mutableStateOf(false) }
    val parameters = action.parameters.mapNotNull { (key, field) ->
        field.parse(values[key])?.let { key to it }
    }.toMap()
    val ready = enabled && parameters.size == action.parameters.size
    if (action.parameters.isEmpty()) {
        val perform = { if (action.confirmationRequired) confirming = true else submit(parameters, false) }
        if (powerOn != null && action.id == (if (powerOn) "turn_off" else "turn_on")) {
            StevoraPowerSwitch(powerOn, action.label, ready, bg, perform)
        } else {
            StevoraControlButton(label = action.label, enabled = ready, onClick = perform)
        }
    } else Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = StevoraDesign.cardShape,
        color = StevoraDesign.surfaceRaised,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (action.parameters.isNotEmpty()) Text(action.label, color = StevoraDesign.foreground)
            action.parameters.forEach { (key, field) ->
                val selected = values[key] ?: reported[key]?.takeIf { field.parse(it) != null }
                if (field.type == "enum") {
                    var expanded by remember(action, key) { mutableStateOf(false) }
                    Box {
                        StevoraControlButton(
                            label = selected ?: if (bg) "Избери стойност" else "Choose value",
                            enabled = enabled,
                            onClick = { expanded = true },
                            prominent = false,
                        )
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            field.options.forEach { option ->
                                DropdownMenuItem(text = { Text(option) }, onClick = {
                                    values = values + (key to option)
                                    expanded = false
                                })
                            }
                        }
                    }
                } else if (key in setOf("brightness_pct", "percentage", "position", "volume_level") &&
                    field.min.isFinite() && field.max.isFinite() && field.min < field.max
                ) {
                    Text(selected ?: "—", color = StevoraDesign.muted)
                    Slider(
                        value = (selected?.toFloatOrNull() ?: field.min.toFloat()).coerceIn(field.min.toFloat(), field.max.toFloat()),
                        onValueChange = { value ->
                            val wireValue = if (field.type == "integer") value.roundToInt().toString() else value.toString()
                            values = values + (key to wireValue)
                        },
                        enabled = enabled,
                        colors = stevoraControlSliderColors(),
                        valueRange = field.min.toFloat()..field.max.toFloat(),
                    )
                } else if (field.type == "number" || field.type == "integer") {
                    OutlinedTextField(
                        value = selected.orEmpty(),
                        onValueChange = { values = values + (key to it) },
                        label = { Text(action.label) },
                        enabled = enabled,
                        singleLine = true,
                    )
                }
            }
            StevoraControlButton(
                label = if (action.parameters.isEmpty()) action.label else if (bg) "Приложи" else "Apply",
                enabled = ready,
                onClick = { if (action.confirmationRequired) confirming = true else submit(parameters, false) },
            )
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(action.label) },
            confirmButton = {
                TextButton(enabled = ready, onClick = {
                    confirming = false
                    submit(parameters, true)
                }) { Text(if (bg) "Потвърди" else "Confirm") }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(if (bg) "Отказ" else "Cancel") }
            },
        )
    }
}
