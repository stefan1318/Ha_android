package io.homeassistant.companion.android.stevora

import kotlin.math.abs
import kotlin.math.round

/**
 * Calculate the next supported climate target without guessing what an
 * arbitrary physical device can do. Only an unconfirmed, typed, server-issued
 * temperature action may be used for a one-tap Wall Panel operation.
 */
internal fun stevoraQuickClimateTarget(
    attributes: Map<String, Any?>,
    action: StevoraAdaptiveAction?,
    direction: Int,
): Number? {
    if (direction !in setOf(-1, 1) || action?.id != "temperature" || action.confirmationRequired) return null
    if (action.parameters.size != 1) return null
    val spec = action.parameters["temperature"] ?: return null
    if (spec.type !in setOf("number", "integer") || !spec.min.isFinite() || !spec.max.isFinite() ||
        spec.min >= spec.max) return null

    val current = (attributes["temperature"] as? Number)?.toDouble()?.takeIf(Double::isFinite) ?: return null
    val step = spec.step.takeIf { it.isFinite() && it > 0 }
        ?: (attributes["target_temp_step"] as? Number)?.toDouble()?.takeIf { it.isFinite() && it > 0 }
        ?: 1.0
    val minimum = maxOf(
        spec.min,
        (attributes["min_temp"] as? Number)?.toDouble()?.takeIf(Double::isFinite) ?: spec.min,
    )
    val maximum = minOf(
        spec.max,
        (attributes["max_temp"] as? Number)?.toDouble()?.takeIf(Double::isFinite) ?: spec.max,
    )
    val next = round((current + direction * step) * 10000.0) / 10000.0
    if (next !in minimum..maximum) return null
    return if (spec.type == "integer") {
        next.takeIf { abs(it - round(it)) < 0.00001 }?.toInt()
    } else {
        next
    }
}
