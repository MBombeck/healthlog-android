package dev.healthlog.android.screens.dashboard.tiles

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.DashboardSnapshotBriefing
import dev.healthlog.android.models.InsightsTargetsResponseDTO
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences

/** The tile of a kind: the sleep has its own, every other one the common one. */
@Composable
fun DashboardTileRouter(
    metric: DashboardMetric,
    dataState: MetricDataState,
    modifier: Modifier = Modifier,
    liveTodayStepsOverride: Double? = null,
    digest: ComprehensiveDigest? = null,
    targets: InsightsTargetsResponseDTO? = null,
    snapshot: DashboardSnapshotBriefing? = null,
    size: HLDashboardTile.Size = HLDashboardTile.Size.compact,
    units: UnitPreferences = UnitPreferences.standard,
) {
    val verdicts = TileTrendVerdicts(targets = targets, snapshot = snapshot, digest = digest, units = units)
    if (metric.kind == MetricKind.sleep) return SleepCompositeTile(metric, modifier, trendVerdicts = verdicts, size = size)
    val averages = DashboardTileTargetResolver.averages(metric.kind, digest)
    HLDashboardTile(
        HLDashboardTile(
            metric = metric,
            size = size,
            dataState = dataState,
            liveTodayStepsOverride = liveTodayStepsOverride,
            avg7 = averages?.avg7,
            avg30 = averages?.avg30,
            targetBand = DashboardTileTargetResolver.targetBand(metric.kind, targets, units),
            trendVerdicts = verdicts,
            deviation = DashboardTileDeviation.resolve(metric.kind, snapshot),
            units = units,
        ),
        modifier,
    )
}

// omitted: matchedNamespace: the number does not fly into the page here
