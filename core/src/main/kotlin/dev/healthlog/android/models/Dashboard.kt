package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import kotlinx.serialization.Serializable

/** Which way a value went, as the server says it. */
@Serializable(with = TrendIndicator.Serializer::class)
enum class TrendIndicator(override val rawValue: String) : RawRepresentable {
    up("up"),
    down("down"),
    flat("flat"),

    /** No earlier window, or a word this build does not know. */
    unknown("unknown"),
    ;

    object Serializer : TolerantServerEnum<TrendIndicator>(entries, unknownFallback = unknown, wireVocabulary = "dashboard trend")
}

/** The ring of the day. */
@Serializable
data class ComplianceSnapshot(val scheduledToday: Int, val takenToday: Int)

// omitted: DashboardSummary, DashboardMetric, HealthScore: the home page, with its own package
// omitted: Greeting, SkipUnknown, compliance, date, deliversTrendWindow, direction, displayValue, greeting: fields and helpers of the home page, with its package
// omitted: hasDisplayableBloodPressureSnapshot, hasSchedule, highlightInsight, id, kind, lastUpdated, latestValue: fields and helpers of the home page, with its package
// omitted: metric, metrics, ratio, resolve, ringAccessibilityLabel, salutation, secondaryValue, sparkline, title: fields and helpers of the home page, with its package
// omitted: pulseMeasure: which rate the pulse card carries, with the home page
// omitted: titleKey, trendSentiment, trendWindowDays, unit, unitKey, updatedAt: fields and helpers of the home page, with its package
