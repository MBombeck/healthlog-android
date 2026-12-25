package dev.healthlog.android.screens.dashboard.tiles

import androidx.compose.ui.graphics.Color
import dev.healthlog.android.designsystem.HLScoreBandPalette
import dev.healthlog.android.models.DashboardSnapshotBriefing
import dev.healthlog.android.models.DashboardTileComparison
import dev.healthlog.android.models.DashboardWidgetId
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys

/** Where the means of a tile lie against the person's own range. Judged and worded by the server, carried here. */
data class DashboardTileDeviation(
    val avg7: DashboardTileComparison.Verdict? = null,
    val avg30: DashboardTileComparison.Verdict? = null,
    val line: String? = null,
) {
    /** The band of the mean the line names: the week's where it has a side, else the month's. */
    val lineBand: DashboardTileComparison.Band?
        get() = listOfNotNull(avg7, avg30).firstOrNull { it.side != null }.let { sided -> if (sided != null) sided.band else avg7?.band ?: avg30?.band }

    companion object {
        val none = DashboardTileDeviation()

        /** The resting heart rate stands in the place of the pulse and reads its entry. */
        fun widgetId(`for`: MetricKind): String? =
            if (`for` == MetricKind.restingHeartRate) DashboardWidgetId.pulse else DashboardWidgetId.id(forMetricKind = `for`)

        fun resolve(
            kind: MetricKind,
            snapshot: DashboardSnapshotBriefing?,
            isOpen: Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.dashboardTileComparisonBands),
        ): DashboardTileDeviation {
            val comparison = widgetId(kind)?.takeIf { isOpen }?.let { snapshot?.tileComparison?.get(it) } ?: return none
            return DashboardTileDeviation(comparison.avg7, comparison.avg30, comparison.line?.ifEmpty { null })
        }
    }
}

/** The token of the score rings. */
val DashboardTileComparison.Band.token: HLScoreBandPalette.Token
    get() = when (this) {
        DashboardTileComparison.Band.good -> HLScoreBandPalette.good
        DashboardTileComparison.Band.fair -> HLScoreBandPalette.fair
        DashboardTileComparison.Band.low -> HLScoreBandPalette.low
    }

val DashboardTileComparison.Band.color: Color get() = token.color
