package dev.healthlog.android.screens.dashboard.tiles

import dev.healthlog.android.designsystem.TrendChip
import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.DashboardSnapshotBriefing
import dev.healthlog.android.models.InsightsTargetsResponseDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricSummary
import dev.healthlog.android.models.TrendDirectionSentiment
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.models.TrendSentiment
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.availabilitySummaryKey
import dev.healthlog.android.models.displayDelta
import dev.healthlog.android.models.transform
import dev.healthlog.android.screens.charts.MetricChartMath
import dev.healthlog.android.util.localized
import kotlin.math.abs
import kotlin.math.pow

/**
 * Where the arrow of a tile points and where its colour comes from, always from
 * the server. The colour: the person's own target, then the verdict of the
 * snapshot, then the one of the card. Without any the arrow is quiet.
 *
 * iOS draws the arrow of the card, which compares months. The web app draws the
 * last seven days, and one account must not see two arrows for one value.
 */
class TileTrendVerdicts(
    targets: Map<String, TrendDirectionSentiment>,
    directions: Map<String, TrendDirectionSentiment>,
    weightTrend: TrendDirectionSentiment?,
    private val summaries: Map<String, MetricSummary>? = null,
    private val units: UnitPreferences = UnitPreferences.standard,
) {
    private val targets = targets.filterValues { it != TrendDirectionSentiment.unknown }
    private val directions = directions.filterValues { it != TrendDirectionSentiment.unknown }
    private val weightTrend = weightTrend.takeIf { it != TrendDirectionSentiment.unknown }

    /** Either side may be missing: just started, offline, an older server. */
    constructor(targets: InsightsTargetsResponseDTO?, snapshot: DashboardSnapshotBriefing?, digest: ComprehensiveDigest? = null, units: UnitPreferences = UnitPreferences.standard) : this(
        targets = targets?.targets.orEmpty().mapNotNull { target -> target.direction?.let { target.type to it.direction } }.toMap(),
        directions = snapshot?.directions.orEmpty().mapValues { it.value.direction },
        weightTrend = snapshot?.weightTrend?.direction,
        summaries = digest?.summaries,
        units = units,
    )

    private fun summary(`for`: DashboardMetric): MetricSummary? = `for`.kind.availabilitySummaryKey?.let { summaries?.get(it) }

    /** The slope of seven days, else that of thirty, as the change over a week. The card's own arrow only where the server sent no summary. */
    fun trend(`for`: DashboardMetric): TrendIndicator {
        val summary = summary(`for`) ?: return `for`.dashboardTrend
        // The server leaves a slope out while too few days stand behind it.
        val perDay = (summary.slope7 ?: summary.slope30)?.slope ?: return TrendIndicator.unknown
        val change = shown(perDay * 7, `for`.kind)
        return when {
            !change.isFinite() -> TrendIndicator.unknown
            abs(change) < 0.5 * 10.0.pow(-fractionDigits(`for`.kind)) -> TrendIndicator.flat
            change > 0 -> TrendIndicator.up
            else -> TrendIndicator.down
        }
    }

    /** The server counts the sleep in minutes, its tile shows hours. */
    private fun shown(change: Double, kind: MetricKind): Double = if (kind == MetricKind.sleep) change / 60 else units.displayDelta(change, kind)

    /** `metricFractionDigits` of the web app: what rounds away on the tile is no change. */
    private fun fractionDigits(kind: MetricKind): Int =
        units.transform(kind).fractionDigits ?: if (kind.availabilitySummaryKey in wholeNumberTypes) 0 else 1

    fun mode(`for`: DashboardMetric): TrendChip.Mode {
        val verdict = MetricChartMath.bandTargetType(`for`.kind)?.let { targets[it] }
            ?: `for`.kind.availabilitySummaryKey?.let { directions[it] }
            ?: weightTrend.takeIf { `for`.kind == MetricKind.weight }
        if (verdict != null) return TrendChip.Mode.ServerSentiment(verdict)
        // The word of the card is about its month, not about an arrow of the week.
        return `for`.trendSentiment?.takeIf { it != TrendSentiment.unknown && summary(`for`) == null }?.let { TrendChip.Mode.ServerVerdict(it) } ?: TrendChip.Mode.Neutral
    }

    companion object {
        val none = TileTrendVerdicts(targets = emptyMap(), directions = emptyMap(), weightTrend = null)

        /** `isWholeNumberMetric` of the web app, as far as this app knows the types. */
        private val wholeNumberTypes = setOf(
            "PULSE", "RESTING_HEART_RATE", "WALKING_HEART_RATE_AVERAGE", "HEART_RATE_VARIABILITY", "HRV_RMSSD", "OXYGEN_SATURATION", "RESPIRATORY_RATE",
            "ACTIVE_ENERGY_BURNED", "BASAL_ENERGY_BURNED", "TIME_IN_DAYLIGHT", "EXERCISE_MINUTES", "STAND_MINUTES", "MINDFUL_MINUTES", "INDOOR_CO2",
            "ACTIVITY_STEPS", "FLIGHTS_CLIMBED", "FALL_COUNT", "STAND_HOURS", "BREATHING_DISTURBANCES", "SLEEP_DISTURBANCE_COUNT", "IRREGULAR_RHYTHM_NOTIFICATION",
            "HIGH_HEART_RATE_EVENT", "LOW_HEART_RATE_EVENT", "WALKING_STEADINESS_EVENT", "BREATHING_DISTURBANCE_EVENT", "AUDIO_EXPOSURE_EVENT",
            "PAIN_NRS", "PHQ9_SCORE", "GAD7_SCORE", "WHO5_SCORE", "SCI_SCORE", "RESILIENCE", "VISCERAL_FAT", "VASCULAR_AGE",
        )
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
    verdicts.mode(this).spokenClause(verdicts.trend(this))?.let { ", $it" }.orEmpty()

/** Direction and verdict. Null without either. */
fun DashboardMetric.spokenTrendWithVerdict(verdicts: TileTrendVerdicts): String? {
    val trend = verdicts.trend(this)
    val clause = verdicts.mode(this).spokenClause(trend) ?: return null
    return trend.spokenDirection?.let { "$it, $clause" }
}

/** Null for a direction nobody knows. */
internal val TrendIndicator.spokenDirection: String?
    get() = when (this) {
        TrendIndicator.up -> localized("Trend rising")
        TrendIndicator.down -> localized("Trend falling")
        TrendIndicator.flat -> localized("Trend stable")
        TrendIndicator.unknown -> null
    }
