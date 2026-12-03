package io.homeassistant.companion.android.stevora

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** STEVORA UI/UX 3: shared tokens for native home, rooms and climate screens. */
internal object StevoraDesign {
    val background = Color(0xFF090B13)
    val surface = Color(0xFF151C2D)
    val surfaceRaised = Color(0xFF242B42)
    val accent = Color(0xFF9AF4DE)
    val foreground = Color(0xFFF3F5FF)
    val muted = Color(0xFFA7B3CD)
    val border = Color(0xFF434F6C)
    val success = Color(0xFF65E9C5)
    val gradient = Brush.verticalGradient(listOf(Color(0xFF272044), background, Color(0xFF112936)))
    val hero = Brush.horizontalGradient(listOf(Color(0xFF17343C), Color(0xFF302748)))
    val cardShape = RoundedCornerShape(22.dp)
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
