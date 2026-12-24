package dev.healthlog.android.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLHeadingLine
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlBottomBar
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.scrollDismissesKeyboard

/** The frame every native setup screen shares: symbol, question, one line under it, the answers, and the actions pinned at the lower edge. */
@Composable
internal fun SetupStepScaffold(
    symbol: String,
    title: String,
    message: String,
    isWorking: Boolean,
    canContinue: Boolean = true,
    onContinue: () -> Unit,
    /** Null for a question that has to be answered. */
    onSkip: (() -> Unit)? = null,
    content: (@Composable () -> Unit)?,
) = HlBottomBar(
    bar = {
        Column(verticalArrangement = Arrangement.spacedBy(HLLayout.rowGap), horizontalAlignment = Alignment.CenterHorizontally) {
            HLButton(
                localizedString("Continue"), Modifier.testTag("setup.step.continue"), isLoading = isWorking,
                enabled = canContinue && !isWorking, action = onContinue,
            )
            if (onSkip != null) HLLinkButton(localizedString("setup.step.skip"), Modifier.testTag("setup.step.skip"), enabled = !isWorking, action = onSkip)
        }
    },
    modifier = Modifier.fillMaxSize(),
) { barHeight ->
    CompositionLocalProvider(LocalSafeAreaInsets provides PaddingValues(bottom = barHeight)) {
        HLPage(Modifier.scrollDismissesKeyboard()) {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.rowGap)) {
                Image(symbol, font = Font.hlIcon(HLIconSize.display), foregroundStyle = HLText.primary)
                Question(title)
                Text(message, HLTextRole.pageSubtitle)
            }
            content?.invoke()
        }
    }
}

/** On one line while it fits, a little smaller if need be. iOS cuts a longer one, and here it is the question. */
@Composable
private fun Question(title: String) {
    val size = LocalDynamicTypeSize.current
    var isCut by remember(title, size) { mutableStateOf(false) }
    Text(
        title,
        Modifier.semantics { heading() },
        HLTextRole.pageTitle.font,
        HLTextRole.pageTitle.color,
        lineLimit = if (isCut) null else HLHeadingLine.lineLimit(size),
        minimumScaleFactor = HLHeadingLine.scale(at = size),
        onTextLayout = { if (it.isLineEllipsized(it.lineCount - 1)) isCut = true },
    )
}
