package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.DiscoveredCorrelation
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.displayName
import dev.healthlog.android.screens.dashboard.displayName

/** What a pair unfolds: how sure it is, the pages of its two sides, and whether it matters to the person. */
@Composable
fun InsightsCorrelationFollowUpSection(pair: DiscoveredCorrelation, onSelectMetric: ((MetricKind) -> Unit)? = null, relevance: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
        Text(
            InsightsCorrelationsDiscoveryBlock.statLine(pair), Modifier.testTag("insights.correlations.detail.stats"),
            Font.hlCaption.weight(Font.Weight.medium).monospacedDigit(), HLText.secondary,
        )
        if (onSelectMetric != null) {
            for (kind in InsightsCorrelationsDiscoveryBlock.drillIns(pair)) {
                HLRowButton({ onSelectMetric(kind) }, Modifier.testTag("insights.correlations.detail.metric.${kind.rawValue}")) {
                    HLRow(localizedString("insights.correlations.detail.openMetric", kind.displayName))
                }
            }
        }
        relevance()
    }

// inlined: metricLink, drillIns: in the section
// omitted: onAskCoach, askCoachLink, Ask the coach about this, insights.correlations.discovery.askCoach: no page of iOS hands the action in, so the line never shows there either
