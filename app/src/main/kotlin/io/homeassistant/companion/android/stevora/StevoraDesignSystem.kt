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
