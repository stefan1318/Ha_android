package io.homeassistant.companion.android.stevora

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.homeassistant.companion.android.common.data.integration.Entity

internal enum class StevoraIconActivity {
    OFFLINE, INACTIVE, OBSERVING, ACTIVE, SPINNING, LIT, HEATING, COOLING, MOVING,
}

internal fun stevoraIconActivity(domain: String, category: String, state: String, hvacAction: String?): StevoraIconActivity = when {
    state == "unknown" || state == "unavailable" -> StevoraIconActivity.OFFLINE
    state in setOf("off", "closed", "locked", "idle", "standby", "paused", "disarmed") -> StevoraIconActivity.INACTIVE
    domain == "fan" && state == "on" -> StevoraIconActivity.SPINNING
    (domain == "light" || category == "lighting") && state == "on" -> StevoraIconActivity.LIT
    domain == "climate" && (hvacAction ?: state) in setOf("heating", "preheating", "heat", "defrosting") -> StevoraIconActivity.HEATING
    domain == "climate" && (hvacAction ?: state) in setOf("cooling", "cool") -> StevoraIconActivity.COOLING
    domain == "climate" && (hvacAction == "idle" || hvacAction == "off") -> StevoraIconActivity.INACTIVE
    state in setOf("opening", "closing") -> StevoraIconActivity.MOVING
    (domain == "climate" && state in setOf("auto", "heat_cool", "fan_only", "dry")) ||
        state in setOf("on", "playing", "open", "unlocked", "locked_open", "alarm", "triggered", "cleaning", "running") ->
        StevoraIconActivity.ACTIVE
    else -> StevoraIconActivity.OBSERVING
}

@Composable
internal fun StevoraLiveDeviceIcon(entity: Entity, category: String, icon: String?, connected: Boolean) {
    val activity = if (connected) {
        stevoraIconActivity(entity.domain, category, entity.state, entity.attributes["hvac_action"] as? String)
    } else {
        StevoraIconActivity.OFFLINE
    }
    val rgb = (entity.attributes["rgb_color"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }
    val tint by animateColorAsState(
        targetValue = when (activity) {
            StevoraIconActivity.HEATING -> Color(0xFFFFA56B)
            StevoraIconActivity.LIT -> if (rgb?.size == 3) {
                Color(rgb[0].coerceIn(0, 255), rgb[1].coerceIn(0, 255), rgb[2].coerceIn(0, 255))
            } else {
                Color(0xFFFFD475)
            }
            StevoraIconActivity.SPINNING, StevoraIconActivity.ACTIVE -> StevoraDesign.success
            StevoraIconActivity.COOLING, StevoraIconActivity.MOVING, StevoraIconActivity.OBSERVING -> StevoraDesign.accent
            else -> StevoraDesign.muted
        },
        label = "stevora-icon-tint",
    )
    val angle = if (activity == StevoraIconActivity.SPINNING) {
        val transition = rememberInfiniteTransition(label = "stevora-fan")
        val rotation by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(1250, easing = LinearEasing)),
            label = "stevora-fan-rotation",
        )
        rotation
    } else {
        0f
    }
    val glyph = if (icon.isNullOrEmpty()) {
        when {
            activity == StevoraIconActivity.HEATING -> "♨"
            activity == StevoraIconActivity.COOLING -> "❄"
            entity.domain == "lock" -> if (entity.state == "unlocked") "🔓" else "🔒"
            entity.domain == "media_player" && entity.state == "playing" -> "▶"
            entity.domain == "media_player" && entity.state == "paused" -> "Ⅱ"
            else -> stevoraDeviceGlyph(category)
        }
    } else {
        stevoraDeviceGlyph(category, icon)
    }
    val inactive = activity in setOf(StevoraIconActivity.INACTIVE, StevoraIconActivity.OFFLINE)
    Box(
        modifier = Modifier.size(42.dp).clearAndSetSemantics { }
            .background(tint.copy(alpha = if (inactive) 0.08f else 0.22f), CircleShape)
            .border(1.dp, tint.copy(alpha = if (inactive) 0.22f else 0.65f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, color = tint, fontSize = 22.sp, modifier = Modifier.rotate(angle).alpha(if (inactive) 0.55f else 1f))
        if (activity == StevoraIconActivity.OFFLINE || activity == StevoraIconActivity.MOVING) {
            Text(
                if (activity == StevoraIconActivity.OFFLINE) "!" else if (entity.state == "opening") "↑" else "↓",
                color = StevoraDesign.foreground,
                fontSize = 10.sp,
                modifier = Modifier.align(Alignment.BottomEnd).background(StevoraDesign.surface, CircleShape),
            )
        }
    }
}
