package dev.healthlog.android.repositories

import dev.healthlog.android.models.DailyPulseValue
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** The pulse of each day for the report. */
suspend fun MeasurementsRepository.dailyPulse(from: Instant, to: Instant): List<DailyPulseValue> = api.send(
    APIRequest.get<SeriesBatchPulseWire>(
        "/api/measurements/series-batch", query = listOf("types" to "PULSE", "from" to iso8601(from), "to" to iso8601(to)),
    ),
).days

/** Only the pulse. A row that cannot be read is left out. */
@Serializable(with = SeriesBatchPulseWire.Serializer::class)
data class SeriesBatchPulseWire(val days: List<DailyPulseValue>) {
    @Serializable(with = Row.Serializer::class)
    internal data class Row(val value: DailyPulseValue) {
        object Serializer : HandWrittenCodable<Row>("SeriesBatchPulseWire.Row") {
            override fun init(c: KeyedDecodingContainer) = Row(
                DailyPulseValue(
                    day = c.decodeDate("measuredAt"),
                    mean = c.decode<Double>("value"),
                    count = tryOrNull { c.decodeIfPresent<Int>("count") } ?: 0,
                    min = tryOrNull { c.decodeIfPresent<Double>("minValue") },
                    max = tryOrNull { c.decodeIfPresent<Double>("maxValue") },
                ),
            )
        }
    }

    internal object Serializer : HandWrittenCodable<SeriesBatchPulseWire>("SeriesBatchPulseWire") {
        override fun init(c: KeyedDecodingContainer): SeriesBatchPulseWire {
            val series = c.nestedContainer("series")
            return SeriesBatchPulseWire(tryOrNull { series.decodeLossyArray<Row>("PULSE") }.orEmpty().map { it.value })
        }
    }
}

/** The days of several kinds in one request, by the name of the type. For the kinds the series route does not know; the server takes sixteen. */
internal suspend fun MeasurementsRepository.dailyValues(types: List<String>, from: Instant, to: Instant): Map<String, List<DailyPulseValue>> = api.send(
    APIRequest.get<SeriesBatchWire>(
        "/api/measurements/series-batch", query = listOf("types" to types.joinToString(","), "from" to iso8601(from), "to" to iso8601(to)),
    ),
).days

/** What cannot be read of one type costs the others nothing. */
@Serializable(with = SeriesBatchWire.Serializer::class)
internal data class SeriesBatchWire(val days: Map<String, List<DailyPulseValue>>) {
    internal object Serializer : HandWrittenCodable<SeriesBatchWire>("SeriesBatchWire") {
        override fun init(c: KeyedDecodingContainer): SeriesBatchWire {
            val types = c.decode<Map<String, JsonElement>>("series").keys
            val series = c.nestedContainer("series")
            return SeriesBatchWire(types.associateWith { type -> tryOrNull { series.decodeLossyArray<SeriesBatchPulseWire.Row>(type) }.orEmpty().map { it.value } })
        }
    }
}
// omitted: SeriesKeys: the key stands where it is read
