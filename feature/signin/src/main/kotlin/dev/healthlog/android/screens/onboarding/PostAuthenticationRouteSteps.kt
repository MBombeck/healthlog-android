package dev.healthlog.android.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString

/** The app asks whether the setup is done. Shown, because a form that stops answering looks like a hang. */
@Composable
internal fun CompletionLookupStep() = Column(
    Modifier.fillMaxSize().padding(horizontal = HLSpace.xl).semantics(mergeDescendants = true) {},
    Arrangement.spacedBy(HLSpace.md, Alignment.CenterVertically),
    Alignment.CenterHorizontally,
) {
    ProgressView(controlSize = ControlSize.large)
    Text(localizedString("onboarding.route.checking"), font = Font.hlSubhead, foregroundStyle = HLText.secondary, multilineTextAlignment = TextAlign.Center)
}
