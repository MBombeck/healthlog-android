package dev.healthlog.android.models

import dev.healthlog.android.cache.EmptyCacheAnswer
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.SeriesDayStats
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import kotlin.math.sqrt
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
data class MeasurementListResponse(val measurements: List<Measurement>, val meta: ListMeta? = null) {
    @Serializable
    data class ListMeta(val total: Int? = null, val limit: Int? = null, val offset: Int? = null)
}

/**
 * The points of a chart. The server has converted glucose already and says so
 * in [unit]; converting again would be off by 18 times.
 */
@Serializable(with = MeasurementSeries.Serializer::class)
data class MeasurementSeries(
    val kind: MetricKind,
    val points: List<SeriesPoint>,
    val stats: SeriesStats,
    /** Null from an older server, then the kind's own counts. See [resolvedUnit]. */
    val unit: String? = null,
    val direction: TrendVerdict? = null,
    val change: SeriesChange? = null,
    /** Null before v1.43, empty when there is nothing to draw. */
    val referenceLines: List<SeriesReferenceLine>? = null,
    /**
     * The steps of each day as the server counts them, the oldest first; null
     * for every other kind and from an older server. Then [points] holds one
     * point for each day, so nothing adds up the readings of several sources.
     */
    val dayTotals: List<SeriesDayTotal>? = null,
    /** Of the full series, kept when the points are thinned out. Never on the wire. */
    val dayStats: SeriesDayStats? = null,
) : EmptyCacheAnswer {
    fun replacing(points: List<SeriesPoint>, stats: SeriesStats? = null, dayStats: SeriesDayStats? = null): MeasurementSeries =
        copy(points = points, stats = stats ?: this.stats, dayStats = dayStats ?: this.dayStats)

    internal object Serializer : HandWrittenCodable<MeasurementSeries>("MeasurementSeries") {
        override fun init(c: KeyedDecodingContainer): MeasurementSeries {
            val rawKind = c.decode<String>("kind")
            val known = MetricKind.entries.fromRawValue(rawKind)
            if (known == null) {
                UnknownServerEnumLog.noteFirstSighting(
                    of = rawKind, vocabulary = "series kind", consequence = "decoded as the unknown sentinel, points kept",
                )
            }
            val rows = c.decode<List<SeriesPoint>>("points")
            val rowStats = c.decode<SeriesStats>("stats")
            val dayTotals = if (known == MetricKind.steps) tryOrNull { c.decodeIfPresent<List<SeriesDayTotal>>("dayTotals") } else null
            // `stats` counts single rows, so it goes with the points.
            val points = dayTotals?.let(SeriesDayTotal::points) ?: rows
            return MeasurementSeries(
                kind = known ?: MetricKind.unknown,
                points = points,
                stats = if (dayTotals == null) rowStats else SeriesDayTotal.stats(points),
                unit = c.decodeIfPresent<String>("unit"),
                // Each on its own: a block it cannot read is "not sent", never a failed chart.
                direction = tryOrNull { c.decodeIfPresent<TrendVerdict>("direction") },
                change = tryOrNull { c.decodeIfPresent<SeriesChange>("change") },
                referenceLines = SeriesReferenceLine.decodeList(from = c, forKey = "referenceLines"),
                dayTotals = dayTotals,
            )
        }

        override fun encode(value: MeasurementSeries, c: KeyedEncodingContainer) {
            c.encode(value.kind, "kind")
            c.encode(value.points, "points")
            c.encode(value.stats, "stats")
            c.encodeIfPresent(value.unit, "unit")
            c.encodeIfPresent(value.direction, "direction")
            c.encodeIfPresent(value.change, "change")
            c.encodeIfPresent(value.referenceLines, "referenceLines")
            c.encodeIfPresent(value.dayTotals, "dayTotals")
        }
    }

    fun resolvedUnit(`for`: MetricKind): String = if (unit.isNullOrEmpty()) `for`.unit else unit

    override val isEmptyAnswer: Boolean
        get() = points.isEmpty()
}

@Serializable
data class SeriesPoint(
    val id: String,
    val at: WireDate,
    val value: Double,
    /** The diastolic half of a blood pressure. */
    val secondary: Double? = null,
    /** `YYYY-MM-DD` of the account when the value is one of a whole day, see [onDeviceDays]. Never on the wire. */
    @Transient val dayKey: String? = null,
)

/** One day of `dayTotals`: the person's own calendar day, one source for each. A day without a reading is missing, never 0. */
@Serializable
data class SeriesDayTotal(
    /** `YYYY-MM-DD`. */
    val day: String,
    val value: Double,
    /** The source the day is counted from, as sent (`GARMIN`). */
    val source: String,
) {
    val rowID: String
        get() = "day:$day"

    companion object {
        /** One point for each day, at its noon and today no later than now. Its id is no row to edit. */
        fun points(totals: List<SeriesDayTotal>): List<SeriesPoint> {
            val now = HLClock.now()
            return totals.mapNotNull { total ->
                CalendarDate.localDay(total.day)?.let { noon ->
                    val at = if (Calendar.current.isDate(noon, inSameDayAs = now)) minOf(noon, now) else noon
                    SeriesPoint(id = total.rowID, at = at, value = total.value)
                }
            }
        }

        fun stats(points: List<SeriesPoint>): SeriesStats {
            if (points.isEmpty()) return SeriesStats(mean = 0.0, min = 0.0, max = 0.0, stdDev = 0.0, count = 0)
            val values = points.map { it.value }
            val mean = values.sum() / values.size
            val variance = values.sumOf { (it - mean) * (it - mean) } / values.size
            return SeriesStats(mean = mean, min = values.min(), max = values.max(), stdDev = sqrt(variance), count = values.size)
        }
    }
}

@Serializable
data class SeriesStats(val mean: Double, val min: Double, val max: Double, val stdDev: Double, val count: Int)

/** Where a value starts to warn, and where it is critical. */
@Serializable
data class EffectiveRange(
    val kind: MetricKind,
    val warnLow: Double? = null,
    val warnHigh: Double? = null,
    val criticalLow: Double? = null,
    val criticalHigh: Double? = null,
)

// omitted: phoneCountsToday: the steps the phone counts itself are not shown here, they come from the server like every other day
