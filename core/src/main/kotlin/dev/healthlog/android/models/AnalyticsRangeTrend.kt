package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** The mean of a window against the mean of the one before. */
@Serializable(with = AnalyticsRangeTrend.Serializer::class)
data class AnalyticsRangeTrend(
    /** `7d`, `30d`, `90d`, `1y`. */
    val range: String,
    val windowDays: Int,
    val delta: Double?,
    val deltaPct: Double?,
    val trend: TrendIndicator,
    /** Null from an older server: then the figures are in the stored unit. */
    val unit: String? = null,
) {
    /** Then the figures are shown as sent and never converted again. */
    val isInAccountUnit: Boolean
        get() = unit != null

    val shownChange: ShownChange?
        get() = if (trend != TrendIndicator.unknown && delta != null && delta.isFinite()) ShownChange(delta, trend) else null

    /** A tuple in Swift. */
    data class ShownChange(val delta: Double, val trend: TrendIndicator)

    internal object Serializer : HandWrittenCodable<AnalyticsRangeTrend>("AnalyticsRangeTrend") {
        override fun init(c: KeyedDecodingContainer) = AnalyticsRangeTrend(
            range = c.decodeIfPresent<String>("range").orEmpty(),
            windowDays = tryOrNull { c.decodeIfPresent<Int>("windowDays") } ?: 0,
            delta = tryOrNull { c.decodeIfPresent<Double>("delta") },
            deltaPct = tryOrNull { c.decodeIfPresent<Double>("deltaPct") },
            trend = tryOrNull { c.decodeIfPresent<TrendIndicator>("trend") } ?: TrendIndicator.unknown,
            unit = tryOrNull { c.decodeIfPresent<String>("unit") }?.ifEmpty { null },
        )
    }
}
