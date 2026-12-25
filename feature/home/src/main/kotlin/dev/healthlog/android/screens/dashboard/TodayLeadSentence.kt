package dev.healthlog.android.screens.dashboard

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.localizedString

/** The sentence of the day in the first card. It stands whole, and a tap opens the briefing on the overview of the insights. */
@Composable
fun TodayLeadSentence(
    text: String,
    lineLimit: Int?,
    onOpenBriefing: () -> Unit,
    modifier: Modifier = Modifier,
    accessibilityIdentifier: String = "dashboard.lead",
) {
    Button(
        onOpenBriefing,
        modifier.fillMaxWidth().testTag(accessibilityIdentifier).tapHint(localizedString("dashboard.lead.opensBriefing")),
        style = hlPressable(),
    ) {
        Text(
            text, HLTextRole.prose,
            Modifier.fillMaxWidth().redactable(TodayLayout.standardLeadLines),
            lineLimit = lineLimit,
        )
    }
}
