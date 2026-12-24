package dev.healthlog.android.models

import dev.healthlog.android.cache.EmptyCacheAnswer
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.SeriesDayStats
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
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
            return MeasurementSeries(
                kind = known ?: MetricKind.unknown,
                points = c.decode<List<SeriesPoint>>("points"),
                stats = c.decode<SeriesStats>("stats"),
                unit = c.decodeIfPresent<String>("unit"),
                // Each on its own: a block it cannot read is "not sent", never a failed chart.
                direction = tryOrNull { c.decodeIfPresent<TrendVerdict>("direction") },
                change = tryOrNull { c.decodeIfPresent<SeriesChange>("change") },
                referenceLines = SeriesReferenceLine.decodeList(from = c, forKey = "referenceLines"),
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
