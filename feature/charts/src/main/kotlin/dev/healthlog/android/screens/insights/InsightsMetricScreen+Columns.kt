package dev.healthlog.android.screens.insights

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.HLPageColumns
import dev.healthlog.android.designsystem.HLStatGrid
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.hasValue
import dev.healthlog.android.models.isOutsideRange
import dev.healthlog.android.models.suppressesAggregateStats
import dev.healthlog.android.screens.charts.DrillDownRow
import dev.healthlog.android.screens.charts.StatsRow

object InsightsMetricColumns {
    /** Two columns only when both have something, else one would stand beside a hole. */
    fun columns(leading: Boolean, trailing: Boolean): HLPageColumns = if (leading && trailing) HLPageColumns.sideBySide else HLPageColumns.single
}

/** The latest reading and the 30 days. */
@Composable
internal fun InsightsMetricScreenState.readingColumn() {
    lastMeasurementBlock()
    statusBlock()
}

internal val InsightsMetricScreenState.hasReadingColumn: Boolean
    get() = store.latestPoint != null || hasStatusCard

/** The assessment and the key figures. */
@Composable
internal fun InsightsMetricScreenState.statisticsColumn() {
    AssessmentCard(assessment, isLoading = assessmentLoading && assessment == null, failed = assessmentFailed && !assessmentLoading)
    statsBlock()
}

internal val InsightsMetricScreenState.hasStatisticsColumn: Boolean
    get() = showsStats || AssessmentCard.resolveState(
        assessment, isLoading = assessmentLoading && assessment == null, failed = assessmentFailed && !assessmentLoading,
    ) != AssessmentCardState.Suppressed

/** Not for counts of events, where one of them would be its own minimum, mean and maximum. */
internal val InsightsMetricScreenState.showsStats: Boolean
    get() = store.stats != null && store.dataState.hasValue && !kind.suppressesAggregateStats

@Composable
internal fun InsightsMetricScreenState.statsBlock() {
    if (!showsStats) return
    val units = services.settingsStore.unitPreferences
    if (kind == MetricKind.bloodPressure && store.diastolicStats != null) {
        HLStatGrid(
            listOf(
                bloodPressureStatsSection(localizedString("insights.bp.stats.systolic"), store.stats, store.median, units),
                bloodPressureStatsSection(localizedString("insights.bp.stats.diastolic"), store.diastolicStats, store.diastolicMedian, units),
            ),
        )
    } else {
        StatsRow(StatsRow(store.stats, store.median, store.displayUnit(units), kind, units))
    }
}

// omitted: InsightsHRVOtherMeasureRow: the way to the other measure of the variability, with the page of the variability
/** The way to all readings. An empty period with readings elsewhere says that they lie outside of it. */
@Composable
internal fun InsightsMetricScreenState.linksColumn(routes: InsightsMetricRoutes) {
    val open = routes.openMeasurements ?: return
    DrillDownRow(store.recentInRange.size, hasDataOutsideRange = store.dataState.isOutsideRange, leavesApp = routes.measurementsOpenOutside, action = open)
}
