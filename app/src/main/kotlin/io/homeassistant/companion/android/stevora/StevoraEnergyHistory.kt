package io.homeassistant.companion.android.stevora

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

internal data class StevoraEnergyReading(val value: Double, val unit: String)

internal data class StevoraEnergySample(val time: Instant, val reading: StevoraEnergyReading)

internal fun stevoraEnergyReading(state: String, unit: String?): StevoraEnergyReading? {
    val value = state.toDoubleOrNull()?.takeIf(Double::isFinite) ?: return null
    return when (unit) {
        "W" -> StevoraEnergyReading(value / 1_000, "kW")
        "kW" -> StevoraEnergyReading(value, "kW")
        "Wh" -> StevoraEnergyReading(value / 1_000, "kWh")
        "kWh" -> StevoraEnergyReading(value, "kWh")
        else -> null
    }
}

internal fun stevoraEnergySamples(records: JsonArray, unit: String): List<StevoraEnergySample> {
    return records.mapNotNull { item ->
        val record = item as? JsonObject ?: return@mapNotNull null
        val attributes = (record["a"] ?: record["attributes"]) as? JsonObject ?: return@mapNotNull null
        val state = ((record["s"] ?: record["state"]) as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        val recordedUnit = (attributes["unit_of_measurement"] as? JsonPrimitive)?.contentOrNull
        val reading = stevoraEnergyReading(state, recordedUnit)?.takeIf { it.unit == unit } ?: return@mapNotNull null
        val time = (record["lu"] ?: record["last_updated"]) as? JsonPrimitive ?: return@mapNotNull null
        val instant = if (time.isString) {
            runCatching { Instant.parse(time.content) }.getOrNull()
        } else {
            time.doubleOrNull?.takeIf { it.isFinite() && it in -62_135_596_800.0..253_402_300_799.0 }
                ?.let { Instant.ofEpochMilli((it * 1_000).toLong()) }
        } ?: return@mapNotNull null
        StevoraEnergySample(instant, reading)
    }.associateBy { it.time }.values.sortedBy { it.time }.takeLast(600)
}

internal fun StevoraEnergyReading.localizedLabel(bgLanguage: Boolean): String {
    val locale = Locale.forLanguageTag(if (bgLanguage) "bg" else "en")
    val formatter = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 6 }
    return "${formatter.format(value)} $unit"
}

@Composable
internal fun StevoraEnergyHistory(
    unit: String,
    connected: Boolean,
    bgLanguage: Boolean,
    load: suspend (startTime: String, endTime: String) -> JsonArray?,
) {
    fun label(bg: String, en: String): String = if (bgLanguage) bg else en
    var requested by remember { mutableStateOf(false) }
    var hours by remember { mutableStateOf(24) }
    var retry by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var samples by remember { mutableStateOf(emptyList<StevoraEnergySample>()) }
    LaunchedEffect(unit, connected, requested, hours, retry) {
        samples = emptyList()
        failed = false
        loading = false
        if (!requested || !connected) return@LaunchedEffect
        loading = true
        try {
            val end = Instant.now()
            val records = load(end.minus(hours.toLong(), ChronoUnit.HOURS).toString(), end.toString())
            if (records == null) failed = true else samples = stevoraEnergySamples(records, unit)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { requested = true }, enabled = connected && !requested) {
            Text(label("История на енергията", "Energy history"))
        }
        if (requested) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (choice in listOf(6, 24, 72)) {
                    FilterChip(selected = hours == choice, onClick = { hours = choice }, label = { Text("$choice h") })
                }
            }
            when {
                !connected -> Text(label("Няма връзка с Hub", "Hub is offline"))
                loading -> Text(label("Зареждане…", "Loading…"))
                failed -> {
                    Text(label("Историята е недостъпна", "History is unavailable"))
                    OutlinedButton(onClick = { retry++ }) { Text(label("Опитай отново", "Retry")) }
                }
                samples.isEmpty() -> Text(label("Няма измервания за периода", "No readings in this period"))
                else -> StevoraEnergyChart(samples, bgLanguage)
            }
        }
    }
}

@Composable
private fun StevoraEnergyChart(samples: List<StevoraEnergySample>, bgLanguage: Boolean) {
    val latest = samples.last()
    val low = samples.minOf { it.reading.value }
    val high = samples.maxOf { it.reading.value }
    val firstTime = samples.first().time.toEpochMilli()
    val elapsed = (latest.time.toEpochMilli() - firstTime).coerceAtLeast(1)
    val date = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
        .withLocale(Locale.forLanguageTag(if (bgLanguage) "bg" else "en")).withZone(ZoneId.systemDefault())
    val summary = "${latest.reading.localizedLabel(bgLanguage)} · ${date.format(latest.time)}"
    if (samples.size > 1) {
        Canvas(Modifier.fillMaxWidth().height(100.dp).semantics { contentDescription = summary }) {
            val path = Path()
            samples.forEachIndexed { index, sample ->
                val progress = if (high == low) 0.5 else (sample.reading.value - low) / (high - low)
                val x = ((sample.time.toEpochMilli() - firstTime).toDouble() / elapsed).toFloat() * size.width
                val y = (1 - progress.toFloat()) * size.height
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, StevoraDesign.accent, style = Stroke(width = 2.dp.toPx()))
        }
    }
    Text(summary)
}
