package dev.healthlog.android.screens.dashboard.tiles

import dev.healthlog.android.designsystem.TrendChip
import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.DashboardSnapshotBriefing
import dev.healthlog.android.models.InsightsTargetsResponseDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.TrendDirectionSentiment
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.models.TrendSentiment
import dev.healthlog.android.models.availabilitySummaryKey
import dev.healthlog.android.screens.charts.MetricChartMath
import dev.healthlog.android.util.localized

/**
 * Where the colour of a tile's arrow comes from, always from the server: the
 * person's own target, then the verdict of the snapshot, then the one of the
 * card. Without any the arrow is quiet.
 */
class TileTrendVerdicts(
    targets: Map<String, TrendDirectionSentiment>,
    directions: Map<String, TrendDirectionSentiment>,
    weightTrend: TrendDirectionSentiment?,
) {
    private val targets = targets.filterValues { it != TrendDirectionSentiment.unknown }
    private val directions = directions.filterValues { it != TrendDirectionSentiment.unknown }
    private val weightTrend = weightTrend.takeIf { it != TrendDirectionSentiment.unknown }

    /** Either side may be missing: just started, offline, an older server. */
    constructor(targets: InsightsTargetsResponseDTO?, snapshot: DashboardSnapshotBriefing?) : this(
        targets = targets?.targets.orEmpty().mapNotNull { target -> target.direction?.let { target.type to it.direction } }.toMap(),
        directions = snapshot?.directions.orEmpty().mapValues { it.value.direction },
        weightTrend = snapshot?.weightTrend?.direction,
    )

    fun mode(`for`: DashboardMetric): TrendChip.Mode {
        val verdict = MetricChartMath.bandTargetType(`for`.kind)?.let { targets[it] }
            ?: `for`.kind.availabilitySummaryKey?.let { directions[it] }
            ?: weightTrend.takeIf { `for`.kind == MetricKind.weight }
        if (verdict != null) return TrendChip.Mode.ServerSentiment(verdict)
        return `for`.trendSentiment?.takeIf { it != TrendSentiment.unknown }?.let { TrendChip.Mode.ServerVerdict(it) } ?: TrendChip.Mode.Neutral
    }

    companion object {
        val none = TileTrendVerdicts(targets = emptyMap(), directions = emptyMap(), weightTrend = null)
    }
}

// From `HLDashboardTile+TrendChip.swift`.

/** The arrow as the server sent it, never worked out here. A card whose arrow follows no month has none. */
val DashboardMetric.dashboardTrend: TrendIndicator
    get() = shownTrend(trend, windowDelivered = deliversTrendWindow, windowDays = trendWindowDays)

fun shownTrend(trend: TrendIndicator, windowDelivered: Boolean, windowDays: Int?): TrendIndicator =
    if (windowDelivered && windowDays == null) TrendIndicator.unknown else trend

/** What the colour says, for the ear. Empty when it says nothing. */
fun DashboardMetric.spokenVerdictSuffix(verdicts: TileTrendVerdicts): String =
    verdicts.mode(this).spokenClause(dashboardTrend)?.let { ", $it" }.orEmpty()

/** Direction and verdict. Null without either. */
fun DashboardMetric.spokenTrendWithVerdict(verdicts: TileTrendVerdicts): String? {
    val clause = verdicts.mode(this).spokenClause(dashboardTrend) ?: return null
    return dashboardTrend.spokenDirection?.let { "$it, $clause" }
}

/** Null for a direction nobody knows. */
internal val TrendIndicator.spokenDirection: String?
    get() = when (this) {
        TrendIndicator.up -> localized("Trend rising")
        TrendIndicator.down -> localized("Trend falling")
        TrendIndicator.flat -> localized("Trend stable")
        TrendIndicator.unknown -> null
    }
