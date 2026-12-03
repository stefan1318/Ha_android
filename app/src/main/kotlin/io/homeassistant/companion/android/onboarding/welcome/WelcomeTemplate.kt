package io.homeassistant.companion.android.onboarding.welcome

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.homeassistant.companion.android.R
import io.homeassistant.companion.android.common.compose.theme.HADimens
import io.homeassistant.companion.android.common.compose.theme.HATextStyle
import io.homeassistant.companion.android.common.compose.theme.MaxButtonWidth
import io.homeassistant.companion.android.stevora.StevoraDesign

private val ICON_SIZE = 120.dp

/**
 * Maximum width applied to the textual content of the welcome screens so it stays readable on
 * large screens. Shared so that any extra [WelcomeTemplate] content (such as a warning) can align
 * with the title and details.
 */
internal val WelcomeContentMaxWidth = MaxButtonWidth

/**
 * Shared layout for the onboarding welcome screens ([WelcomeScreen] and [WelcomeInvitationScreen]).
 *
 * Displays the STEVORA branding, a [title] and [details], any optional [content] placed below
 * the details, and two bottom action buttons: a primary ([primaryButtonText]/[onPrimaryClick]) and a
 * secondary ([secondaryButtonText]/[onSecondaryClick]). An optional [topBar] is shown above the
 * content; pass an [io.homeassistant.companion.android.common.compose.composable.HATopBar] for screens
 * that need top actions.
 */
@Composable
internal fun WelcomeTemplate(
    title: String,
    details: String,
    primaryButtonText: String,
    onPrimaryClick: () -> Unit,
    secondaryButtonText: String,
    onSecondaryClick: () -> Unit,
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Scaffold(
        modifier = modifier,
        containerColor = StevoraDesign.background,
        contentColor = StevoraDesign.foreground,
        topBar = topBar,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .background(StevoraDesign.gradient)
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = HADimens.SPACE4),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(HADimens.SPACE6),
        ) {
            // We use spacer to position the image where we want when there is remaining space in the column using percentage
            val positionPercentage = 0.2f
            Spacer(modifier = Modifier.weight(positionPercentage))

            Image(
                painter = painterResource(R.drawable.stevora_logo),
                contentDescription = "STEVORA",
                modifier = Modifier.size(ICON_SIZE),
            )

            Text(
                text = title,
                style = HATextStyle.Headline.copy(color = StevoraDesign.foreground),
                modifier = Modifier.widthIn(max = WelcomeContentMaxWidth),
            )
            Text(
                text = details,
                style = HATextStyle.Body.copy(color = StevoraDesign.muted),
                modifier = Modifier.widthIn(max = WelcomeContentMaxWidth),
            )

            content()

            Spacer(modifier = Modifier.weight(1f - positionPercentage))

            BottomButtons(
                primaryButtonText = primaryButtonText,
                onPrimaryClick = onPrimaryClick,
                secondaryButtonText = secondaryButtonText,
                onSecondaryClick = onSecondaryClick,
            )
        }
    }
}

@Composable
private fun BottomButtons(
    primaryButtonText: String,
    onPrimaryClick: () -> Unit,
    secondaryButtonText: String,
    onSecondaryClick: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HADimens.SPACE4),
    ) {
        Button(
            onClick = onPrimaryClick,
            modifier = Modifier.widthIn(max = WelcomeContentMaxWidth).fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = StevoraDesign.accent,
                contentColor = StevoraDesign.background,
            ),
        ) { Text(primaryButtonText) }

        TextButton(
            onClick = onSecondaryClick,
            modifier = Modifier.padding(bottom = HADimens.SPACE6),
            colors = ButtonDefaults.textButtonColors(contentColor = StevoraDesign.accent),
        ) { Text(secondaryButtonText) }
    }
}
