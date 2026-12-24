package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** `GET /api/mood/analytics`: the mean of every day, and which way it goes. The trend is the server's or there is none. */
@Serializable(with = MoodAnalyticsEnrichment.Serializer::class)
data class MoodAnalyticsEnrichment(
    val slope7: Double?,
    val slope30: Double?,
    val slope90: Double?,
    val avg30LastMonth: Double?,
    val avg30LastYear: Double?,
    /** The oldest first. */
    val days: List<Day> = emptyList(),
    val direction7: TrendDirection? = null,
    val direction30: TrendDirection? = null,
) {
    @Serializable
    data class Day(
        /** `YYYY-MM-DD` in the zone of the account. */
        val date: String,
        /** 1 to 5. */
        val score: Double,
        val samples: Int,
    )

    internal object Serializer : HandWrittenCodable<MoodAnalyticsEnrichment>("MoodAnalyticsEnrichment") {
        override fun init(c: KeyedDecodingContainer): MoodAnalyticsEnrichment {
            val days = c.decodeLossyArray<Day>("entries")
            val summary = tryOrNull { c.nestedContainer("summary") }
                ?: return MoodAnalyticsEnrichment(null, null, null, null, null, days)
            val (slope7, direction7) = slope(summary, "slope7")
            val (slope30, direction30) = slope(summary, "slope30")
            return MoodAnalyticsEnrichment(
                slope7 = slope7,
                slope30 = slope30,
                slope90 = slope(summary, "slope90").first,
                avg30LastMonth = tryOrNull { summary.decodeIfPresent<Double>("avg30LastMonth") },
                avg30LastYear = tryOrNull { summary.decodeIfPresent<Double>("avg30LastYear") },
                days = days,
                direction7 = direction7,
                direction30 = direction30,
            )
        }

        override fun encode(value: MoodAnalyticsEnrichment, c: KeyedEncodingContainer) {
            c.encode(value.days, "entries")
            val summary = KeyedEncodingContainer(c.json)
            summary.encodeIfPresent(value.slope7?.let { TrendSlope(slope = it, direction = value.direction7) }, "slope7")
            summary.encodeIfPresent(value.slope30?.let { TrendSlope(slope = it, direction = value.direction30) }, "slope30")
            summary.encodeIfPresent(value.slope90, "slope90")
            summary.encodeIfPresent(value.avg30LastMonth, "avg30LastMonth")
            summary.encodeIfPresent(value.avg30LastYear, "avg30LastYear")
            c.encode(summary.finish(), "summary")
        }

        /** An object with its direction, or a bare number from an older row of the cache. */
        private fun slope(c: KeyedDecodingContainer, key: String): Pair<Double?, TrendDirection?> {
            val value = tryOrNull { c.decodeIfPresent<TrendSlope>(key) }
            if (value != null) return if (value.slope == null) null to null else value.slope to value.direction
            return tryOrNull { c.decodeIfPresent<Double>(key) } to null
        }
    }
}
// omitted: RootKeys, SummaryKeys: the names stand where they are read
