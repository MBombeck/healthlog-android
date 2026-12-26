package dev.healthlog.android.screens.lifecircumstances

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.lifecircumstances.LifeDerived

/** The screenings the server names by the answers, each with its reasons and its source. */
@Composable
internal fun LifeScreeningHintsCard(hints: List<LifeDerived.ScreeningHint>) = HLCard(
    localizedString("life.screening.cardTitle"),
    Modifier.testTag("life.screening"),
    footer = localizedString("life.screening.noReminder"),
) { for (hint in hints) key(hint.id) { HintRow(hint) } }

@Composable
private fun HintRow(hint: LifeDerived.ScreeningHint) = Column(
    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("life.screening.${hint.id.rawValue}"),
    Arrangement.spacedBy(HLSpace.xxs),
) {
    Text(LifeCopy.screeningTitle(hint.id), font = Font.hlSubhead.weight(Font.Weight.semibold), foregroundStyle = HLText.primary)
    Text(LifeCopy.screeningStatus(hint.status), font = Font.hlSubhead, foregroundStyle = HLText.secondary)
    for (reason in hint.reasonKeys.mapNotNull(LifeCopy::screeningReason)) Text(reason, HLTextRole.rowSubtitle)
    LifeSourceLink(hint.sourceLabel, hint.sourceURL)
}
// inlined: HLWholeWordText: Text here breaks a line between words only
