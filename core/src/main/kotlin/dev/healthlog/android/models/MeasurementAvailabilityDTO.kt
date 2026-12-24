package dev.healthlog.android.models

import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/**
 * How many readings each type has, with the latest one and the averages. One
 * row for everyone who reads the slice; each takes its own part of it.
 */
@Serializable(with = MeasurementAvailabilityDTO.Serializer::class)
data class MeasurementAvailabilityDTO(
    val summaries: Map<String, CountSummary>,
    /** Why the page about the recovery has nothing to draw. Null when it has something. */
    val recoveryEmpty: String? = null,
    /** The account's measure of the variability, as the server decided. Means nothing without [reportsHRVMeasure]. */
    val hrvMeasure: MetricKind? = null,
    /** The answer named the measure, null included. An older server names none, and [HRVMeasureRule] decides here. */
    val reportsHRVMeasure: Boolean = false,
) {
    @Serializable
    data class CountSummary(
        val count: Int? = null,
        val latest: Double? = null,
        val mean: Double? = null,
        /** Null without a reading in the last 30 days. */
        val avg30: Double? = null,
    )

    companion object {
        /** Taken when the server does not give a reason. */
        const val unreportedReason = "general"

        /** The same request for every reader. */
        val request: APIRequest<MeasurementAvailabilityDTO>
            get() = APIRequest.get<MeasurementAvailabilityDTO>("/api/analytics", query = listOf("slice" to "summaries"))
    }

    internal object Serializer : HandWrittenCodable<MeasurementAvailabilityDTO>("MeasurementAvailabilityDTO") {
        override fun init(c: KeyedDecodingContainer): MeasurementAvailabilityDTO {
            // Null says that there is something to draw, and so does a value that cannot be read.
            val recoveryEmpty = if (c.contains("recoveryEmpty")) tryOrNull { c.decodeIfPresent<String>("recoveryEmpty") } else unreportedReason
            val namesNone = c.contains("hrvMeasure") && c.decodeNil("hrvMeasure")
            val named = if (c.contains("hrvMeasure") && !namesNone) tryOrNull { c.decode<String>("hrvMeasure") } else null
            val hrvMeasure = named?.let { HRVMeasureRule.kind(forWire = it) }
            return MeasurementAvailabilityDTO(
                summaries = c.decode<Map<String, CountSummary>>("summaries"),
                recoveryEmpty = recoveryEmpty,
                hrvMeasure = hrvMeasure,
                reportsHRVMeasure = namesNone || hrvMeasure != null,
            )
        }

        /** Writes the null of the reason too, so a stored row is never taken for the answer of an older server. */
        override fun encode(value: MeasurementAvailabilityDTO, c: KeyedEncodingContainer) {
            c.encode(value.summaries, "summaries")
            value.recoveryEmpty?.let { c.encode(it, "recoveryEmpty") } ?: c.encodeNil("recoveryEmpty")
            if (value.reportsHRVMeasure) value.hrvMeasure?.availabilitySummaryKey?.let { c.encode(it, "hrvMeasure") } ?: c.encodeNil("hrvMeasure")
        }
    }
}
