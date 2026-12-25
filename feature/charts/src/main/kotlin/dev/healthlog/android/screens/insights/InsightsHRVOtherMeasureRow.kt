package dev.healthlog.android.screens.insights

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.stores.RecoveryInsightsStore

/** The way from the variability in the account's own measure to the readings in the other one. The two never share a chart. */
@Composable
internal fun InsightsHRVOtherMeasureRow(shownKind: MetricKind, store: RecoveryInsightsStore, open: (MetricKind) -> Unit) {
    val other = store.otherHRVMeasure(besides = shownKind) ?: return
    HLCard(null, layout = HLCardLayout.rows) {
        HLSettingsActionRow(
            localizedString("measurements.typeHeartRateVariability"), HLSettingsActionRow.Presents.push, Modifier.testTag("insights.metric.hrv.otherMeasure"),
            icon = other.descriptor.sfSymbol, subtitle = localizedString("insights.hrv.otherMeasure.subtitle"),
        ) { open(other) }
    }
}
// inlined: InsightsHRVOtherMeasurePage: InsightsPageRoute.OtherHRVMeasure, a page of the metric that asks for no assessment
// inlined: InsightsHRVOtherMeasurePage, InsightsMetricScreen: InsightsPageRoute.OtherHRVMeasure, which the app turns into the page
