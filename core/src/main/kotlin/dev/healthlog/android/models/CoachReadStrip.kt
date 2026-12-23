package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/**
 * The first line of `GET /api/insights/coach-read`: the person's usual range
 * and where the latest reading sits. The second one, the driver, is a
 * correlation the page shows anyway.
 */
@Serializable(with = CoachReadStrip.Serializer::class)
data class CoachReadStrip(val baseline: Baseline?) {
    /** Everything in the stored unit. */
    @Serializable(with = BaselineSerializer::class)
    data class Baseline(
        val low: Double,
        val high: Double,
        val latest: Double,
        /** `YYYY-MM-DD` in the zone of the record. */
        val latestDate: String?,
        /** Null from an older server: then nobody can tell today's reading from an old one, and the app says nothing. */
        val latestIsToday: Boolean?,
        val placement: Placement,
        /** A glucose day still under way: [latest] is its mean so far, the range the one of the same hours. */
        val isSameHours: Boolean = false,
    ) {
        enum class Placement(override val rawValue: String) : RawRepresentable {
            within("within"),
            above("above"),
            below("below"),
        }
    }

    internal object BaselineSerializer : HandWrittenCodable<Baseline>("CoachReadStrip.Baseline") {
        override fun init(c: KeyedDecodingContainer) = Baseline(
            low = c.decode<Double>("low"),
            high = c.decode<Double>("high"),
            latest = c.decode<Double>("latest"),
            latestDate = tryOrNull { c.decodeIfPresent<String>("latestDate") },
            latestIsToday = tryOrNull { c.decodeIfPresent<Boolean>("latestIsToday") },
            placement = Baseline.Placement.entries.fromRawValue(c.decode<String>("placement")) ?: throw SerializationException("unknown placement"),
            isSameHours = tryOrNull { c.decodeIfPresent<String>("basis") } == "sameHours",
        )
    }

    /** A baseline that cannot be read is no baseline. */
    internal object Serializer : HandWrittenCodable<CoachReadStrip>("CoachReadStrip") {
        override fun init(c: KeyedDecodingContainer) = CoachReadStrip(tryOrNull { c.decodeIfPresent<Baseline>("baseline") })
    }
}
