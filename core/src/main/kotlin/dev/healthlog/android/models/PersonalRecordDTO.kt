package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import dev.healthlog.android.util.tryDecode
import java.time.Instant
import kotlinx.serialization.Serializable

/** One row of `GET /api/personal-records`. */
@Serializable(with = PersonalRecordDTO.Serializer::class)
data class PersonalRecordDTO(
    val id: String,
    val userId: String,
    val metricType: String,
    val metricSlot: String?,
    val direction: Direction,
    val value: Double,
    val unit: String,
    val achievedAt: Instant,
    val sourceMeasurementId: String?,
    val source: String,
    val externalId: String?,
    val createdAt: Instant,
    /** What is usual for age and sex, from a norm the server names. */
    val benchmark: RecordBenchmark? = null,
) {
    @Serializable(with = Direction.Serializer::class)
    enum class Direction(override val rawValue: String) : RawRepresentable {
        max("MAX"),
        min("MIN"),

        /** The value is shown without a "highest" or "lowest". */
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<Direction>(entries, unknownFallback = unknown, wireVocabulary = "personal record direction")
    }

    /** Stored in the unit of the server; read in the one of the account, unless the row names another unit. */
    fun accountTransform(units: UnitPreferences): UnitDisplayTransform {
        val kind = MetricTypeKindResolver.kind(forMetricType = metricType)?.takeIf { it.unitFamily != UnitFamily.bloodPressure }
            ?: return UnitDisplayTransform.identity
        val stamped = unit.trimmingWhitespaces()
        if (stamped.isNotEmpty() && stamped != kind.unit) return UnitDisplayTransform.identity
        return units.transform(`for` = kind)
    }

    fun displayValue(units: UnitPreferences): Double = accountTransform(units).display(value)

    fun displayUnit(units: UnitPreferences): String = accountTransform(units).suffix ?: localizedUnit(unit)

    internal object Serializer : HandWrittenCodable<PersonalRecordDTO>("PersonalRecordDTO") {
        override fun init(c: KeyedDecodingContainer) = PersonalRecordDTO(
            id = c.decode<String>("id"),
            userId = c.decode<String>("userId"),
            metricType = c.decode<String>("metricType"),
            metricSlot = c.decodeIfPresent<String>("metricSlot"),
            direction = c.decode<Direction>("direction"),
            value = c.decode<Double>("value"),
            unit = c.decode<String>("unit"),
            achievedAt = c.decodeDate("achievedAt"),
            sourceMeasurementId = c.decodeIfPresent<String>("sourceMeasurementId"),
            source = c.decode<String>("source"),
            externalId = c.decodeIfPresent<String>("externalId"),
            createdAt = c.decodeDate("createdAt"),
            benchmark = c.tryDecode<RecordBenchmark>("benchmark")?.takeIf { it.isDrawable },
        )
    }

    companion object {
        /** The two words of the server that are no unit in any language. */
        fun localizedUnit(unit: String): String = when (unit.trimmingWhitespaces().lowercase()) {
            "steps" -> localized("dashboard.metric.unit.steps")
            "floors" -> localized("dashboard.metric.unit.floors")
            else -> unit
        }
    }
}
