package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import kotlinx.serialization.Serializable

/** Blood pressure by the part of the day. The server assigns every reading and works out every mean. */
@Serializable(with = BloodPressureTimeOfDay.Serializer::class)
data class BloodPressureTimeOfDay(
    val days: Int,
    val timeZone: String,
    val minReadings: Int,
    val readingCount: Int,
    /** In the server's order. A part this build does not know is left out. */
    val parts: List<PartSummary>,
    /** Null until morning and evening both have [minReadings]. */
    val morningEveningDifference: Difference?,
) {
    enum class Part(override val rawValue: String) : RawRepresentable {
        morning("morning"),
        midday("midday"),
        evening("evening"),
    }

    data class PartSummary(
        val part: Part,
        /** Included. */
        val startHour: Int,
        /** Not included, and smaller than [startHour] where the part runs past midnight. */
        val endHour: Int,
        val readingCount: Int,
        /** Whole mmHg, null below [minReadings]. */
        val systolic: Int?,
        val diastolic: Int?,
        val pulseReadingCount: Int,
        val pulse: Int?,
    ) {
        val hasMean: Boolean
            get() = systolic != null && diastolic != null
    }

    @Serializable
    data class Difference(val systolic: Int, val diastolic: Int)

    val isEmpty: Boolean
        get() = readingCount == 0

    internal object Serializer : HandWrittenCodable<BloodPressureTimeOfDay>("BloodPressureTimeOfDay") {
        override fun init(c: KeyedDecodingContainer) = BloodPressureTimeOfDay(
            days = c.decode<Int>("days"),
            timeZone = c.decodeIfPresent<String>("timeZone").orEmpty(),
            minReadings = c.decode<Int>("minReadings"),
            readingCount = c.decode<Int>("readingCount"),
            parts = c.decode<List<LossyPart>>("parts").mapNotNull { it.value },
            morningEveningDifference = c.decodeIfPresent<Difference>("morningEveningDifference"),
        )
    }

    @Serializable(with = LossyPartSerializer::class)
    internal class LossyPart(val value: PartSummary?)

    internal object LossyPartSerializer : HandWrittenCodable<LossyPart>("BloodPressureTimeOfDay.LossyPart") {
        override fun init(c: KeyedDecodingContainer): LossyPart {
            val part = Part.entries.fromRawValue(c.decode<String>("part")) ?: return LossyPart(value = null)
            return LossyPart(
                PartSummary(
                    part = part,
                    startHour = c.decode<Int>("startHour"),
                    endHour = c.decode<Int>("endHour"),
                    readingCount = c.decode<Int>("readingCount"),
                    systolic = c.decodeIfPresent<Int>("systolic"),
                    diastolic = c.decodeIfPresent<Int>("diastolic"),
                    pulseReadingCount = c.decodeIfPresent<Int>("pulseReadingCount") ?: 0,
                    pulse = c.decodeIfPresent<Int>("pulse"),
                ),
            )
        }
    }
}
