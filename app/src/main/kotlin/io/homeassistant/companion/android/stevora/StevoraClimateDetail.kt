package io.homeassistant.companion.android.stevora

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.homeassistant.companion.android.common.data.integration.Entity
import kotlin.math.round

internal fun stevoraClimateDialOwns(entity: Entity, action: StevoraAdaptiveAction): Boolean {
    if (action.parameters.size != 1) return false
    val schema = action.parameters[action.id] ?: return false
    return when (action.id) {
        "temperature" -> schema.type == "number" && schema.min.isFinite() && schema.max.isFinite() &&
            schema.max > schema.min &&
            (entity.attributes["temperature"] as? Number)?.toDouble()?.isFinite() == true
        "hvac_mode", "fan_mode", "swing_mode", "preset_mode" -> schema.type == "enum" && schema.options.isNotEmpty()
        else -> false
    }
}

@Composable
internal fun StevoraClimateDialog(
    title: String,
    bg: Boolean,
    wide: Boolean,
    dismiss: () -> Unit,
    settings: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier.widthIn(max = if (wide) 760.dp else 440.dp).fillMaxWidth(.94f)
                .background(Brush.linearGradient(listOf(Color(0xFF224767), StevoraDesign.background)), RoundedCornerShape(24.dp))
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), color = StevoraDesign.foreground, style = MaterialTheme.typography.titleMedium)
                if (settings != null) ClimateHeaderButton("⚙︎", localized(bg, "Настройки на устройството", "Device settings"), settings)
                ClimateHeaderButton("×", localized(bg, "Затвори", "Close"), dismiss)
            }
            content()
        }
    }
}

@Composable
private fun ClimateHeaderButton(symbol: String, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = label }) {
        Text(symbol, color = StevoraDesign.foreground, fontSize = 23.sp)
    }
}

@Composable
internal fun StevoraClimateDetail(
    entity: Entity,
    unit: String?,
    bg: Boolean,
    wide: Boolean,
    enabled: Boolean,
    catalog: List<StevoraAdaptiveAction>?,
    legacy: Set<String>,
    submit: (String, Map<String, Any>, Boolean) -> Unit,
) {
    val attributes = entity.attributes
    var pending by remember(entity.entityId) { mutableStateOf<Pair<String, Map<String, Any>>?>(null) }
    val actions = catalog?.filter { stevoraClimateDialOwns(entity, it) }.orEmpty().associateBy { it.id }
    fun change(key: String, parameters: Map<String, Any>) {
        if (actions[key]?.confirmationRequired == true) pending = key to parameters
        else submit(key, parameters, false)
    }
    fun number(key: String) = (attributes[key] as? Number)?.toDouble()?.takeIf(Double::isFinite)
    fun values(key: String, attribute: String) = if (catalog != null) {
        actions[key]?.parameters?.get(key)?.options.orEmpty()
    } else {
        if (key in legacy) (attributes[attribute] as? List<*>)?.filterIsInstance<String>().orEmpty() else emptyList()
    }
    fun temperature(value: Double) = (if (value % 1 == 0.0) value.toInt().toString() else value.toString()) + (unit ?: "°")
    val target = number("temperature")
    val schema = actions["temperature"]?.parameters?.get("temperature")
    val range = if (catalog == null) {
        stevoraTemperatureRange(attributes, unit)
    } else if (schema != null && target != null) {
        val step = schema.step.takeIf { it.isFinite() && it > 0 }
            ?: number("target_temp_step")?.takeIf { it > 0 } ?: 1.0
        val upper = minOf(schema.max, stevoraTemperatureRange(attributes, unit)?.max ?: schema.max)
        fun next(delta: Double) = (round((target + delta) * 10_000) / 10_000).takeIf { it in schema.min..upper }
        if (upper > schema.min) StevoraTemperatureRange(target, schema.min, upper, next(-step), next(step)) else null
    } else {
        null
    }
    val supportsTarget = if (catalog != null) schema != null else "temperature" in legacy
    val controls: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val modes = values("hvac_mode", "hvac_modes")
            if (modes.isNotEmpty()) Text(localized(bg, "Режим на работа", "Operating mode"), color = StevoraDesign.foreground)
            modes.chunked(2).forEach { entries ->
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    entries.forEach { mode ->
                        val icon = when (mode) {
                            "cool" -> "❄"
                            "fan_only" -> "✣"
                            "dry" -> "◈"
                            "auto", "heat_cool" -> "⟳"
                            "heat" -> "♨"
                            "off" -> "⏻"
                            else -> "◉"
                        }
                        StevoraControlButton(
                            label = "$icon ${hvacLabel(mode, bg)}",
                            enabled = enabled,
                            prominent = mode == entity.state,
                            onClick = { if (mode != entity.state) change("hvac_mode", mapOf("hvac_mode" to mode)) },
                        )
                    }
                }
            }
            listOf(
                Triple("fan_mode", "fan_modes", localized(bg, "Вентилатор", "Fan speed")),
                Triple("swing_mode", "swing_modes", localized(bg, "Жалузи", "Air direction")),
                Triple("preset_mode", "preset_modes", localized(bg, "Профил", "Preset")),
            ).forEach { (key, attribute, title) ->
                val options = values(key, attribute)
                if (options.isNotEmpty()) {
                    var expanded by remember(entity.entityId, key) { mutableStateOf(false) }
                    Box {
                        val current = attributes[key]?.toString()?.replace('_', ' ') ?: "—"
                        StevoraControlButton("$title · $current", enabled, { expanded = true }, prominent = false)
                        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                            options.forEach { value ->
                                DropdownMenuItem(text = { Text(value.replace('_', ' ')) }, onClick = {
                                    expanded = false
                                    change(key, mapOf(key to value))
                                })
                            }
                        }
                    }
                }
            }
        }
    }
    val dial: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(176.dp), contentAlignment = Alignment.Center) {
                val ratio = range?.let { ((it.target - it.min) / (it.max - it.min)).coerceIn(0.0, 1.0) } ?: 0.0
                Canvas(Modifier.size(164.dp)) {
                    val stroke = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(Color(0xFF637E9B), 135f, 270f, useCenter = false, style = stroke)
                    if (ratio > 0) drawArc(Color(0xFF63D8FF), 135f, (270 * ratio).toFloat(), useCenter = false, style = stroke)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(localized(bg, "В стаята", "Room temperature"), color = StevoraDesign.muted, fontSize = 12.sp)
                    Text(number("current_temperature")?.let(::temperature) ?: "—", color = StevoraDesign.foreground, fontSize = 36.sp)
                    number("current_humidity")?.let {
                        Text(localized(bg, "Влажност", "Humidity") + " ${it.toInt()}%", color = StevoraDesign.muted, fontSize = 12.sp)
                    }
                }
            }
            if (target != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (supportsTarget && range != null) {
                        StevoraControlButton("−", enabled && range.lower != null, {
                            range.lower?.let { change("temperature", mapOf("temperature" to it)) }
                        }, prominent = false)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(localized(bg, "Зададена", "Setpoint"), color = StevoraDesign.muted, fontSize = 12.sp)
                        Text(temperature(target), color = StevoraDesign.foreground, fontSize = 22.sp)
                    }
                    if (supportsTarget && range != null) {
                        StevoraControlButton("+", enabled && range.higher != null, {
                            range.higher?.let { change("temperature", mapOf("temperature" to it)) }
                        }, prominent = false)
                    }
                }
            } else {
                val low = number("target_temp_low")
                val high = number("target_temp_high")
                if (low != null && high != null && low <= high) {
                    Text(localized(bg, "Зададен диапазон", "Target range") + " ${temperature(low)} – ${temperature(high)}")
                }
            }
        }
    }
    if (wide) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            dial(Modifier.weight(1f))
            controls(Modifier.weight(1f))
        }
    } else {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            controls(Modifier.fillMaxWidth())
            dial(Modifier.fillMaxWidth())
        }
    }
    pending?.let { (key, parameters) ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(actions[key]?.label.orEmpty()) },
            text = { Text(parameters.values.joinToString()) },
            confirmButton = {
                TextButton(enabled = enabled, onClick = {
                    pending = null
                    if (enabled) submit(key, parameters, true)
                }) { Text(localized(bg, "Потвърди", "Confirm")) }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text(localized(bg, "Отказ", "Cancel")) }
            },
        )
    }

}
