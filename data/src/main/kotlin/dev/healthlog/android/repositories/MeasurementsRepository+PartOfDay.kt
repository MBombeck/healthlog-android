package dev.healthlog.android.repositories

import dev.healthlog.android.models.BloodPressureTimeOfDay
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.swiftDescription
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable

/** The chart for one part of the day: a mean per day of the readings that fall into it. */
suspend fun MeasurementsRepository.bloodPressureDailySeries(part: BloodPressureTimeOfDay.Part, from: Instant, to: Instant): List<SeriesPoint> =
    coroutineScope {
        val systolic = async { partOfDayRows("BLOOD_PRESSURE_SYS", part, from, to) }
        val diastolic = async { partOfDayRows("BLOOD_PRESSURE_DIA", part, from, to) }
        val sys = systolic.await()
        val dia = diastolic.await()
        // The server says which part it cut to. Without that it is the whole day.
        if (sys.partOfDay != part.rawValue || dia.partOfDay != part.rawValue) throw PartOfDayNotNarrowed()
        MeasurementsRepository.pairedPoints(systolic = sys.rows, diastolic = dia.rows)
    }

private suspend fun MeasurementsRepository.partOfDayRows(type: String, part: BloodPressureTimeOfDay.Part, from: Instant, to: Instant): PartOfDayRowsWire =
    api.send(
        APIRequest.get<PartOfDayRowsWire>(
            "/api/measurements",
            query = listOf(
                "type" to type,
                "aggregate" to "daily",
                "source" to "rollup",
                "from" to iso8601(from),
                "to" to iso8601(to),
                "partOfDay" to part.rawValue,
                // The default page of 100 would cut half a year.
                "limit" to "365",
            ),
        ),
    )

/** Half a pair is no blood pressure and is not drawn. */
internal fun MeasurementsRepository.Companion.pairedPoints(
    systolic: List<PartOfDayRowsWire.Row>,
    diastolic: List<PartOfDayRowsWire.Row>,
): List<SeriesPoint> {
    val diastolicByBucket = diastolic.groupBy { it.measuredAt }.mapValues { it.value.first() }
    return systolic.mapNotNull { row ->
        val partner = diastolicByBucket[row.measuredAt] ?: return@mapNotNull null
        SeriesPoint(
            id = "partOfDay-${(row.measuredAt.toEpochMilli() / 1000.0).swiftDescription()}",
            at = row.measuredAt,
            value = row.value,
            secondary = partner.value,
        )
    }.sortedBy { it.at }
}

/** The server answered the whole day where a part was asked for. */
class PartOfDayNotNarrowed : Exception() {
    override fun equals(other: Any?): Boolean = other is PartOfDayNotNarrowed
    override fun hashCode(): Int = 1
}

@Serializable(with = PartOfDayRowsWire.Serializer::class)
data class PartOfDayRowsWire(val rows: List<Row>, val partOfDay: String?) {
    @Serializable
    data class Row(val value: Double, val measuredAt: WireDate)

    internal object Serializer : HandWrittenCodable<PartOfDayRowsWire>("PartOfDayRowsWire") {
        override fun init(c: KeyedDecodingContainer) = PartOfDayRowsWire(
            rows = tryOrNull { c.decodeLossyArray<Row>("measurements") }.orEmpty().filter { it.value.isFinite() },
            partOfDay = tryOrNull { c.nestedContainer("meta").decodeIfPresent<String>("partOfDay") },
        )
    }
}

// omitted: LossyRow, row: `decodeLossyArray` does it
