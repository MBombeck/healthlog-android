package dev.healthlog.android.models.custommetrics

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import kotlinx.serialization.Serializable

// Values a person defines and logs for themselves. They are neither synced nor
// part of any export. A logged value keeps the unit it was logged with; another
// unit of the metric later must not rewrite what was.

/** The newest value, beside its metric in the list. */
@Serializable(with = CustomMetricLatestDTO.Serializer::class)
data class CustomMetricLatestDTO(
    /** Null when the server has none. Never 0 in its place. */
    val value: Double?,
    val unit: String,
    val measuredAt: String,
) {
    internal object Serializer : HandWrittenCodable<CustomMetricLatestDTO>("CustomMetricLatestDTO") {
        override fun init(c: KeyedDecodingContainer) = CustomMetricLatestDTO(
            value = c.decodeIfPresent<Double>("value"),
            unit = c.decodeIfPresent<String>("unit") ?: "",
            measuredAt = c.decodeIfPresent<String>("measuredAt") ?: "",
        )

        override fun encode(value: CustomMetricLatestDTO, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.value, "value")
            c.encode(value.unit, "unit")
            c.encode(value.measuredAt, "measuredAt")
        }
    }
}

@Serializable(with = CustomMetricDTO.Serializer::class)
data class CustomMetricDTO(
    val id: String,
    /** The person has no other of this name. */
    val name: String,
    val unit: String,
    /** The range the person finds good. Drawn calmly, never as a verdict. Either end may be open. */
    val targetLow: Double? = null,
    val targetHigh: Double? = null,
    /** Null: the app decides, see [CustomMetricFormat]. */
    val decimals: Int? = null,
    val description: String? = null,
    /** The person agreed that it is compared with other data. Missing is no. */
    val correlationEnabled: Boolean = false,
    val createdAt: String = "",
    val updatedAt: String = "",
    /** Only in the list. Null also when nothing was logged yet. */
    val latest: CustomMetricLatestDTO? = null,
    /** Only in the list. */
    val entryCount: Int = 0,
) {
    val hasTargetBand: Boolean
        get() = targetLow != null || targetHigh != null

    internal object Serializer : HandWrittenCodable<CustomMetricDTO>("CustomMetricDTO") {
        override fun init(c: KeyedDecodingContainer) = CustomMetricDTO(
            id = c.decodeIfPresent<String>("id") ?: "",
            name = c.decodeIfPresent<String>("name") ?: "",
            unit = c.decodeIfPresent<String>("unit") ?: "",
            targetLow = c.decodeIfPresent<Double>("targetLow"),
            targetHigh = c.decodeIfPresent<Double>("targetHigh"),
            decimals = c.decodeIfPresent<Int>("decimals"),
            description = c.decodeIfPresent<String>("description"),
            correlationEnabled = c.decodeIfPresent<Boolean>("correlationEnabled") ?: false,
            createdAt = c.decodeIfPresent<String>("createdAt") ?: "",
            updatedAt = c.decodeIfPresent<String>("updatedAt") ?: "",
            latest = c.decodeIfPresent<CustomMetricLatestDTO>("latest"),
            entryCount = c.decodeIfPresent<Int>("entryCount") ?: 0,
        )

        override fun encode(value: CustomMetricDTO, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encode(value.name, "name")
            c.encode(value.unit, "unit")
            c.encodeIfPresent(value.targetLow, "targetLow")
            c.encodeIfPresent(value.targetHigh, "targetHigh")
            c.encodeIfPresent(value.decimals, "decimals")
            c.encodeIfPresent(value.description, "description")
            c.encode(value.correlationEnabled, "correlationEnabled")
            c.encode(value.createdAt, "createdAt")
            c.encode(value.updatedAt, "updatedAt")
            c.encodeIfPresent(value.latest, "latest")
            c.encode(value.entryCount, "entryCount")
        }
    }
}

@Serializable(with = CustomMetricEntryDTO.Serializer::class)
data class CustomMetricEntryDTO(
    val id: String,
    val customMetricId: String,
    val value: Double?,
    /** The unit of the metric when it was logged. This one is shown. */
    val unit: String,
    val measuredAt: String,
    val note: String? = null,
    val createdAt: String = "",
) {
    /** Listed, but left out of everything that calculates. */
    val valueIsAbsent: Boolean
        get() = value == null

    internal object Serializer : HandWrittenCodable<CustomMetricEntryDTO>("CustomMetricEntryDTO") {
        override fun init(c: KeyedDecodingContainer) = CustomMetricEntryDTO(
            id = c.decodeIfPresent<String>("id") ?: "",
            customMetricId = c.decodeIfPresent<String>("customMetricId") ?: "",
            value = c.decodeIfPresent<Double>("value"),
            unit = c.decodeIfPresent<String>("unit") ?: "",
            measuredAt = c.decodeIfPresent<String>("measuredAt") ?: "",
            note = c.decodeIfPresent<String>("note"),
            createdAt = c.decodeIfPresent<String>("createdAt") ?: "",
        )
    }
}

/** `GET /api/custom-metrics` */
@Serializable(with = ListCustomMetricsResponse.Serializer::class)
data class ListCustomMetricsResponse(val customMetrics: List<CustomMetricDTO>) {
    internal object Serializer : HandWrittenCodable<ListCustomMetricsResponse>("ListCustomMetricsResponse") {
        override fun init(c: KeyedDecodingContainer) =
            ListCustomMetricsResponse(customMetrics = c.decodeIfPresent<List<CustomMetricDTO>>("customMetrics").orEmpty())

        override fun encode(value: ListCustomMetricsResponse, c: KeyedEncodingContainer) = c.encode(value.customMetrics, "customMetrics")
    }
}

@Serializable(with = CustomMetricEntriesMeta.Serializer::class)
data class CustomMetricEntriesMeta(val total: Int, val limit: Int, val offset: Int) {
    internal object Serializer : HandWrittenCodable<CustomMetricEntriesMeta>("CustomMetricEntriesMeta") {
        override fun init(c: KeyedDecodingContainer) = CustomMetricEntriesMeta(
            total = c.decodeIfPresent<Int>("total") ?: 0,
            limit = c.decodeIfPresent<Int>("limit") ?: 0,
            offset = c.decodeIfPresent<Int>("offset") ?: 0,
        )
    }
}

/** `GET /api/custom-metrics/{id}/entries` */
@Serializable(with = ListCustomMetricEntriesResponse.Serializer::class)
data class ListCustomMetricEntriesResponse(val entries: List<CustomMetricEntryDTO>, val meta: CustomMetricEntriesMeta) {
    internal object Serializer : HandWrittenCodable<ListCustomMetricEntriesResponse>("ListCustomMetricEntriesResponse") {
        override fun init(c: KeyedDecodingContainer): ListCustomMetricEntriesResponse {
            val entries = c.decodeIfPresent<List<CustomMetricEntryDTO>>("entries").orEmpty()
            return ListCustomMetricEntriesResponse(
                entries = entries,
                meta = c.decodeIfPresent<CustomMetricEntriesMeta>("meta")
                    ?: CustomMetricEntriesMeta(total = entries.size, limit = entries.size, offset = 0),
            )
        }
    }
}
