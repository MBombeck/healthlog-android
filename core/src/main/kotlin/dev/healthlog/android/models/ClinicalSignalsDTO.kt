package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.encodeDateIfPresent
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryDecode
import java.time.Instant
import kotlinx.serialization.Serializable

// Three reads that point something out and judge nothing.

/** `GET /api/insights/health-status`: what lies outside its usual band today, and what moved to a new level. */
@Serializable(with = InsightsHealthStatusDTO.Serializer::class)
data class InsightsHealthStatusDTO(
    val present: Boolean = false,
    val deviations: List<Deviation> = emptyList(),
    val shifts: List<Shift> = emptyList(),
    val generatedAt: Instant? = null,
) {
    val hasContent: Boolean
        get() = present && (deviations.isNotEmpty() || shifts.isNotEmpty())

    @Serializable(with = Deviation.Serializer::class)
    data class Deviation(
        val type: String,
        val value: Double,
        val center: Double,
        val low: Double,
        val high: Double,
        val direction: String,
        /** What the band describes: `day`, or `sameHours` for this time of day. */
        val basis: String? = null,
    ) {
        val id: String
            get() = type

        /** Null for a type this app does not know. Its row is left out. */
        val metricKind: MetricKind?
            get() = ServerMeasurementType.entries.fromRawValue(type)?.metricKind

        val isAbove: Boolean
            get() = direction == "above"

        internal object Serializer : HandWrittenCodable<Deviation>("InsightsHealthStatusDTO.Deviation") {
            override fun init(c: KeyedDecodingContainer) = Deviation(
                type = c.decodeIfPresent<String>("type") ?: "",
                value = c.decodeIfPresent<Double>("value") ?: 0.0,
                center = c.decodeIfPresent<Double>("center") ?: 0.0,
                low = c.decodeIfPresent<Double>("low") ?: 0.0,
                high = c.decodeIfPresent<Double>("high") ?: 0.0,
                direction = c.decodeIfPresent<String>("direction") ?: "",
                basis = c.tryDecode<String>("basis"),
            )

            override fun encode(value: Deviation, c: KeyedEncodingContainer) {
                c.encode(value.type, "type")
                c.encode(value.value, "value")
                c.encode(value.center, "center")
                c.encode(value.low, "low")
                c.encode(value.high, "high")
                c.encode(value.direction, "direction")
                c.encodeIfPresent(value.basis, "basis")
            }
        }
    }

    /** [breakDate] is the first day of the new level. */
    @Serializable(with = Shift.Serializer::class)
    data class Shift(val metric: String, val breakDate: String, val beforeMean: Double, val afterMean: Double, val direction: String) {
        val id: String
            get() = "$metric-$breakDate"

        val metricKind: MetricKind?
            get() = ServerMeasurementType.entries.fromRawValue(metric)?.metricKind

        val isUp: Boolean
            get() = direction == "up"

        internal object Serializer : HandWrittenCodable<Shift>("InsightsHealthStatusDTO.Shift") {
            override fun init(c: KeyedDecodingContainer) = Shift(
                metric = c.decodeIfPresent<String>("metric") ?: "",
                breakDate = c.decodeIfPresent<String>("breakDate") ?: "",
                beforeMean = c.decodeIfPresent<Double>("beforeMean") ?: 0.0,
                afterMean = c.decodeIfPresent<Double>("afterMean") ?: 0.0,
                direction = c.decodeIfPresent<String>("direction") ?: "",
            )

            override fun encode(value: Shift, c: KeyedEncodingContainer) {
                c.encode(value.metric, "metric")
                c.encode(value.breakDate, "breakDate")
                c.encode(value.beforeMean, "beforeMean")
                c.encode(value.afterMean, "afterMean")
                c.encode(value.direction, "direction")
            }
        }
    }

    internal object Serializer : HandWrittenCodable<InsightsHealthStatusDTO>("InsightsHealthStatusDTO") {
        override fun init(c: KeyedDecodingContainer) = InsightsHealthStatusDTO(
            present = c.decodeIfPresent<Boolean>("present") ?: false,
            deviations = c.decodeIfPresent<List<Deviation>>("deviations").orEmpty(),
            shifts = c.decodeIfPresent<List<Shift>>("shifts").orEmpty(),
            generatedAt = c.decodeDateIfPresent("generatedAt"),
        )

        override fun encode(value: InsightsHealthStatusDTO, c: KeyedEncodingContainer) {
            c.encode(value.present, "present")
            c.encode(value.deviations, "deviations")
            c.encode(value.shifts, "shifts")
            c.encodeDateIfPresent(value.generatedAt, "generatedAt")
        }
    }
}

/** `GET /api/insights/breathing-screening`: what the device measured of the breath at night. A hint, never a diagnosis. */
@Serializable(with = InsightsBreathingScreeningDTO.Serializer::class)
data class InsightsBreathingScreeningDTO(
    val present: Boolean = false,
    val nights: Int = 0,
    /** Lower is better. */
    val recentMeanIndex: Double? = null,
    val trend: String? = null,
    val eventCount: Int = 0,
    /** The word of the device, `elevated` or `not-elevated`. */
    val classification: String? = null,
    val generatedAt: Instant? = null,
) {
    val hasContent: Boolean
        get() = present && (nights > 0 || eventCount > 0)

    val isElevated: Boolean
        get() = classification == "elevated"

    internal object Serializer : HandWrittenCodable<InsightsBreathingScreeningDTO>("InsightsBreathingScreeningDTO") {
        override fun init(c: KeyedDecodingContainer) = InsightsBreathingScreeningDTO(
            present = c.decodeIfPresent<Boolean>("present") ?: false,
            nights = c.decodeIfPresent<Int>("nights") ?: 0,
            recentMeanIndex = c.decodeIfPresent<Double>("recentMeanIndex"),
            trend = c.decodeIfPresent<String>("trend"),
            eventCount = c.decodeIfPresent<Int>("eventCount") ?: 0,
            classification = c.decodeIfPresent<String>("classification"),
            generatedAt = c.decodeDateIfPresent("generatedAt"),
        )

        override fun encode(value: InsightsBreathingScreeningDTO, c: KeyedEncodingContainer) {
            c.encode(value.present, "present")
            c.encode(value.nights, "nights")
            c.encodeIfPresent(value.recentMeanIndex, "recentMeanIndex")
            c.encodeIfPresent(value.trend, "trend")
            c.encode(value.eventCount, "eventCount")
            c.encodeIfPresent(value.classification, "classification")
            c.encodeDateIfPresent(value.generatedAt, "generatedAt")
        }
    }
}

/** `GET /api/insights/labs-changes`: the two newest lab panels side by side. */
@Serializable(with = InsightsLabsChangesDTO.Serializer::class)
data class InsightsLabsChangesDTO(
    val present: Boolean = false,
    val latestDate: String? = null,
    val previousDate: String? = null,
    val changes: List<Change> = emptyList(),
    val generatedAt: Instant? = null,
) {
    val hasContent: Boolean
        get() = present && changes.isNotEmpty()

    @Serializable(with = Change.Serializer::class)
    data class Change(
        val analyte: String,
        val unit: String,
        val latest: Double,
        val previous: Double,
        val delta: Double,
        val direction: String,
        /** Where the newest value stands: `in-range`, `below`, `above` or `unknown`. */
        val status: String,
    ) {
        val id: String
            get() = analyte

        internal object Serializer : HandWrittenCodable<Change>("InsightsLabsChangesDTO.Change") {
            override fun init(c: KeyedDecodingContainer) = Change(
                analyte = c.decodeIfPresent<String>("analyte") ?: "",
                unit = c.decodeIfPresent<String>("unit") ?: "",
                latest = c.decodeIfPresent<Double>("latest") ?: 0.0,
                previous = c.decodeIfPresent<Double>("previous") ?: 0.0,
                delta = c.decodeIfPresent<Double>("delta") ?: 0.0,
                direction = c.decodeIfPresent<String>("direction") ?: "flat",
                status = c.decodeIfPresent<String>("status") ?: "unknown",
            )

            override fun encode(value: Change, c: KeyedEncodingContainer) {
                c.encode(value.analyte, "analyte")
                c.encode(value.unit, "unit")
                c.encode(value.latest, "latest")
                c.encode(value.previous, "previous")
                c.encode(value.delta, "delta")
                c.encode(value.direction, "direction")
                c.encode(value.status, "status")
            }
        }
    }

    internal object Serializer : HandWrittenCodable<InsightsLabsChangesDTO>("InsightsLabsChangesDTO") {
        override fun init(c: KeyedDecodingContainer) = InsightsLabsChangesDTO(
            present = c.decodeIfPresent<Boolean>("present") ?: false,
            latestDate = c.decodeIfPresent<String>("latestDate"),
            previousDate = c.decodeIfPresent<String>("previousDate"),
            changes = c.decodeIfPresent<List<Change>>("changes").orEmpty(),
            generatedAt = c.decodeDateIfPresent("generatedAt"),
        )

        override fun encode(value: InsightsLabsChangesDTO, c: KeyedEncodingContainer) {
            c.encode(value.present, "present")
            c.encodeIfPresent(value.latestDate, "latestDate")
            c.encodeIfPresent(value.previousDate, "previousDate")
            c.encode(value.changes, "changes")
            c.encodeDateIfPresent(value.generatedAt, "generatedAt")
        }
    }
}
