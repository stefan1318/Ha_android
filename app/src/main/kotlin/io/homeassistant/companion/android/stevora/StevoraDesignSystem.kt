package io.homeassistant.companion.android.stevora

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** STEVORA Premium UI 2.0 tokens from contracts/premium-ui/v2/tokens.json. */
internal object StevoraDesign {
    val background = Color(0xFF0B101B)
    val surface = Color(0xFF151D2C)
    val surfaceRaised = Color(0xFF212C40)
    val accent = Color(0xFF9CB9FF)
    val foreground = Color(0xFFF3F5FF)
    val muted = Color(0xFFA7B3CD)
    val border = Color(0xFF434F6C)
    val success = Color(0xFF65E9C5)
    val gridGap = 12.dp
    val deviceCardMinWidth = 286.dp
    val gradient = Brush.verticalGradient(listOf(Color(0xFF25203F), background, Color(0xFF172741)))
    val hero = Brush.horizontalGradient(listOf(Color(0xFF172741), Color(0xFF302748)))
    val controlSurface = Brush.horizontalGradient(listOf(Color(0xFF293752), Color(0xFF152032)))
    val controlActive = Brush.horizontalGradient(listOf(Color(0xFF087B9E), Color(0xFF514C97), Color(0xFF954576)))
    val controlShape = RoundedCornerShape(percent = 50)
    val cardShape = RoundedCornerShape(20.dp)
}

@Composable
internal fun StevoraSectionHeading(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = StevoraDesign.foreground, style = MaterialTheme.typography.titleMedium)
        if (subtitle != null) Text(subtitle, color = StevoraDesign.muted, fontSize = 12.sp)
    }
}

@Composable
internal fun StevoraMetricCard(
    label: String,
    value: String,
    detail: String,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = StevoraDesign.cardShape,
        border = BorderStroke(1.dp, StevoraDesign.border),
        colors = CardDefaults.cardColors(containerColor = StevoraDesign.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label.uppercase(), color = StevoraDesign.muted, fontSize = 11.sp, letterSpacing = 1.sp)
            Text(value, color = StevoraDesign.foreground, fontSize = 25.sp)
            if (detail.isNotBlank()) Text(detail, color = StevoraDesign.accent, fontSize = 11.sp)
        }
    }
}


@Composable
internal fun StevoraDeviceTileFrame(
    color: Color,
    onOpen: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = color),
        shape = StevoraDesign.cardShape,
        border = BorderStroke(1.dp, StevoraDesign.border),
        modifier = Modifier.fillMaxWidth().animateContentSize().clickable(onClick = onOpen),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    }
}


@Composable
internal fun StevoraControlButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    prominent: Boolean = true,
) {
    val fill = if (enabled && prominent) StevoraDesign.controlActive else StevoraDesign.controlSurface
    OutlinedButton(
        modifier = Modifier.clip(StevoraDesign.controlShape).background(fill),
        onClick = onClick,
        enabled = enabled,
        shape = StevoraDesign.controlShape,
        border = BorderStroke(1.dp, StevoraDesign.border),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = StevoraDesign.foreground,
            disabledContentColor = StevoraDesign.muted,
        ),
    ) { Text(label) }
}

@Composable
internal fun stevoraControlSliderColors() = SliderDefaults.colors(
    thumbColor = StevoraDesign.foreground,
    activeTrackColor = StevoraDesign.accent,
    inactiveTrackColor = StevoraDesign.background,
)

internal fun stevoraPowerState(domain: String, state: String): Boolean? = when {
    state in setOf("unknown", "unavailable", "") -> null
    domain in setOf("light", "switch", "fan", "input_boolean", "humidifier") ->
        state.takeIf { it == "on" || it == "off" }?.let { it == "on" }
    domain in setOf("climate", "media_player") -> state != "off"
    else -> null
}

@Composable
internal fun StevoraPowerSwitch(on: Boolean, label: String, enabled: Boolean, bg: Boolean, onClick: () -> Unit) {
    val track = if (on) listOf(Color(0xFF03AB55), Color(0xFF31ED86))
    else listOf(Color(0xFFA7B0B4), Color(0xFFE1E6E8))
    Row(
        modifier = Modifier
            .size(88.dp, 44.dp)
            .alpha(if (enabled) 1f else 0.55f)
            .clip(CircleShape)
            .background(Brush.verticalGradient(track))
            .toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = { onClick() })
            .semantics { contentDescription = label }
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val thumb: @Composable () -> Unit = {
            Box(
                Modifier.size(36.dp).shadow(3.dp, CircleShape)
                    .background(Brush.verticalGradient(listOf(Color(0xFFE9EDF0), Color.White)), CircleShape),
            )
        }
        if (!on) thumb()
        Text(
            text = if (on) { if (bg) "ВКЛ" else "ON" } else { if (bg) "ИЗКЛ" else "OFF" },
            color = if (on) Color(0xFF00371F) else Color(0xFF233238),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        if (on) thumb()
    }
}
