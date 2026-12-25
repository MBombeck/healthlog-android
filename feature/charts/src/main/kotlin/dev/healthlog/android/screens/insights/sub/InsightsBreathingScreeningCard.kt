package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.InsightsBreathingScreeningDTO
import dev.healthlog.android.stores.trend
import dev.healthlog.android.util.localized

/** The breathing of the nights as the device classed it. */
@Composable
fun InsightsBreathingScreeningCard(screening: InsightsBreathingScreeningDTO?) {
    if (screening == null || !screening.hasContent) return
    HLCard(localizedString("clinicalSignals.breathing.title"), Modifier.testTag("insights.clinicalSignals.breathing")) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                Image("lungs.fill", Modifier.clearAndSetSemantics {}, HLTextRole.factLabel.font, HLTextRole.factLabel.color)
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                    Text(InsightsBreathingScreeningCard.classificationText(screening), HLTextRole.rowTitle)
                    Text(InsightsBreathingScreeningCard.detailLine(screening), HLTextRole.rowSubtitle)
                }
            }
            HLSourcesLink(MedicalSourceTopic.Breathing)
        }
    }
}

object InsightsBreathingScreeningCard {
    fun classificationText(screening: InsightsBreathingScreeningDTO): String = when (screening.classification) {
        "elevated" -> localized("clinicalSignals.breathing.classification.elevated")
        "not-elevated" -> localized("clinicalSignals.breathing.classification.notElevated")
        else -> localized("clinicalSignals.breathing.classification.unknown")
    }

    fun detailLine(screening: InsightsBreathingScreeningDTO): String = listOfNotNull(
        localized("clinicalSignals.breathing.nights", screening.nights),
        if (screening.eventCount > 0) localized("clinicalSignals.breathing.events", screening.eventCount) else null,
        when (screening.trend) {
            "up" -> localized("clinicalSignals.breathing.trend.up")
            "down" -> localized("clinicalSignals.breathing.trend.down")
            "stable" -> localized("clinicalSignals.breathing.trend.stable")
            else -> null
        },
        localized("clinicalSignals.breathing.byDevice"),
    ).joinToString(", ")
}
// inlined: trendText: detailLine
