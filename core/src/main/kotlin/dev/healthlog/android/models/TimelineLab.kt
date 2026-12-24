package dev.healthlog.android.models

import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryDecode
import kotlinx.serialization.Serializable

/** The lab part of `GET /api/timeline`: which markers can be drawn, and the values of the ones asked for. */
@Serializable(with = TimelineLabRead.Serializer::class)
data class TimelineLabRead(val availableLabs: List<TimelineLabMarker>, val labSeries: List<TimelineLabSeries>) {
    /** Null for a marker this record does not have. */
    fun series(`for`: String): TimelineLabSeries? = labSeries.firstOrNull { it.key == `for` }

    internal object Serializer : HandWrittenCodable<TimelineLabRead>("TimelineLabRead") {
        override fun init(c: KeyedDecodingContainer) =
            TimelineLabRead(availableLabs = c.lossy<TimelineLabMarker>("availableLabs"), labSeries = c.lossy<TimelineLabSeries>("labSeries"))
    }
}

@Serializable
data class TimelineLabMarker(
    /** `lab:<id>`, by which the marker is asked for. */
    val key: String,
    val biomarkerId: String,
    val name: String,
    /** Its group in the list of labs. Null: "Other". */
    val panel: String? = null,
    val unit: String,
) {
    val id: String
        get() = key
}

@Serializable(with = TimelineLabSeries.Serializer::class)
data class TimelineLabSeries(
    val key: String,
    val biomarkerId: String,
    val name: String,
    val panel: String?,
    /** Of every point. */
    val unit: String,
    val band: TimelineLabBand?,
    /** Oldest first, one for each reading, also for two on one day. */
    val points: List<TimelineLabPoint>,
    /** Readings in a unit that cannot be converted. A line under the drawing says how many. */
    val excluded: Int,
) {
    internal object Serializer : HandWrittenCodable<TimelineLabSeries>("TimelineLabSeries") {
        override fun init(c: KeyedDecodingContainer) = TimelineLabSeries(
            key = c.decode<String>("key"),
            biomarkerId = c.decode<String>("biomarkerId"),
            name = c.decode<String>("name"),
            panel = c.decodeIfPresent<String>("panel"),
            unit = c.decode<String>("unit"),
            band = c.tryDecode<TimelineLabBand>("band"),
            points = c.lossy<TimelineLabPoint>("points"),
            excluded = c.tryDecode<Int>("excluded") ?: 0,
        )
    }
}

/** Either edge may be open. */
@Serializable
data class TimelineLabBand(val low: Double? = null, val high: Double? = null) {
    val isEmpty: Boolean
        get() = low == null && high == null
}

@Serializable(with = TimelineLabPoint.Serializer::class)
data class TimelineLabPoint(
    val id: String,
    val date: String,
    val value: Double,
    /** What the report printed before the conversion. It says how many digits [value] is worth. */
    val sourceValue: Double? = null,
    /** Read from the server, never worked out. */
    val rangeStatus: LabRangeStatus,
    val referenceLow: Double? = null,
    val referenceHigh: Double? = null,
    /** Null as well when the person may not see documents. */
    val report: TimelineLabReport? = null,
) {
    internal object Serializer : HandWrittenCodable<TimelineLabPoint>("TimelineLabPoint") {
        override fun init(c: KeyedDecodingContainer) = TimelineLabPoint(
            id = c.decode<String>("id"),
            date = c.decode<String>("date"),
            value = c.decode<Double>("value"),
            sourceValue = c.tryDecode<Double>("sourceValue"),
            rangeStatus = LabRangeStatus.entries.fromRawValue(c.tryDecode<String>("rangeStatus")) ?: LabRangeStatus.unknown,
            referenceLow = c.tryDecode<Double>("referenceLow"),
            referenceHigh = c.tryDecode<Double>("referenceHigh"),
            report = c.tryDecode<TimelineLabReport>("report"),
        )
    }
}

@Serializable
data class TimelineLabReport(val id: String, val title: String? = null)
