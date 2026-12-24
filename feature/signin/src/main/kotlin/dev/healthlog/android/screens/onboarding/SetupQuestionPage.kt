package dev.healthlog.android.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlBottomBar
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.ScrollView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString

/** The frame of the three questions about the account: symbol, title, one line, the answers, and "Continue" and "Later" at the lower edge. iOS writes it out in each step. */
@Composable
internal fun SetupQuestionPage(
    icon: String,
    title: String,
    subtitle: String,
    /** Begins the identifiers of the two buttons: `<name>.continue`, `<name>.skip`. */
    name: String,
    /** Between the answers. */
    spacing: Dp = HLSpace.lg,
    isLoading: Boolean = false,
    dismissesKeyboard: Boolean = false,
    /** What the last "Continue" left to say. */
    notices: @Composable () -> Unit = {},
    onContinue: () -> Unit,
    onSkip: () -> Unit,
    content: @Composable () -> Unit,
) = HlBottomBar(
    bar = {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm), horizontalAlignment = Alignment.CenterHorizontally) {
            notices()
            HLButton(localizedString("Continue"), Modifier.testTag("$name.continue"), size = HLButton.Size.large, isLoading = isLoading, action = onContinue)
            HLLinkButton(localizedString("Later"), Modifier.testTag("$name.skip"), action = onSkip)
        }
    },
    modifier = Modifier.fillMaxSize(),
    page = HLColor.background,
) { barHeight ->
    CompositionLocalProvider(LocalSafeAreaInsets provides PaddingValues(bottom = barHeight)) {
        ScrollView(dismissesKeyboard = dismissesKeyboard) {
            Column(Modifier.fillMaxWidth().padding(start = HLSpace.xl, top = HLSpace.xxl, end = HLSpace.xl), Arrangement.spacedBy(HLSpace.xl)) {
                Column(Modifier.entranceAfter(milliseconds = 0), Arrangement.spacedBy(HLSpace.sm)) {
                    Image(icon, font = Font.hlIcon(HLIconSize.display), foregroundStyle = HLText.primary)
                    Text(title, font = Font.hlTitle1, foregroundStyle = HLText.primary)
                    Text(subtitle, font = Font.hlBody, foregroundStyle = HLText.secondary)
                }
                Column(Modifier.entranceAfter(milliseconds = 50), Arrangement.spacedBy(spacing)) { content() }
                Spacer(Modifier.height(HLSpace.xxl))
            }
        }
    }
}

/** One line in the colour of a problem, above the buttons. */
@Composable
internal fun SetupProblemLine(text: String, identifier: String) =
    Text(text, Modifier.testTag(identifier), Font.hlCaption, HLColor.statusBad, multilineTextAlignment = TextAlign.Center)
