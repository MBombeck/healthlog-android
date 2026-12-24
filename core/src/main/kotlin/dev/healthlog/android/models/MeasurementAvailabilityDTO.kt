package dev.healthlog.android.models

import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.tryDecode
import kotlinx.serialization.Serializable

/** `GET /api/analytics?slice=summaries`: how many readings each type has, the newest one and the mean of the last 30 days. */
@Serializable(with = MeasurementAvailabilityDTO.Serializer::class)
data class MeasurementAvailabilityDTO(
    val summaries: Map<String, CountSummary>,
    /** Why the page of the recovery has nothing to draw. Null: there is something. */
    val recoveryEmpty: String? = null,
    /** The measure of the heart rate variability the server chose. Counts only with [reportsHRVMeasure]. */
    val hrvMeasure: MetricKind? = null,
    val reportsHRVMeasure: Boolean = false,
) {
    @Serializable
    data class CountSummary(val count: Int? = null, val latest: Double? = null, val mean: Double? = null, val avg30: Double? = null)

    /** Both late fields tell "null" from "not sent": the first is an answer, the second an older server. */
    internal object Serializer : HandWrittenCodable<MeasurementAvailabilityDTO>("MeasurementAvailabilityDTO") {
        override fun init(c: KeyedDecodingContainer): MeasurementAvailabilityDTO {
            val measure = c.tryDecode<String>("hrvMeasure")?.let { HRVMeasureRule.kind(forWire = it) }
            return MeasurementAvailabilityDTO(
                summaries = c.decode<Map<String, CountSummary>>("summaries"),
                recoveryEmpty = if (c.contains("recoveryEmpty")) c.tryDecode<String>("recoveryEmpty") else unreportedReason,
                hrvMeasure = measure,
                reportsHRVMeasure = c.contains("hrvMeasure") && (measure != null || c.decodeNil("hrvMeasure")),
            )
        }

        override fun encode(value: MeasurementAvailabilityDTO, c: KeyedEncodingContainer) {
            c.encode(value.summaries, "summaries")
            if (value.recoveryEmpty == null) c.encodeNil("recoveryEmpty") else c.encode(value.recoveryEmpty, "recoveryEmpty")
            if (value.reportsHRVMeasure) {
                val key = value.hrvMeasure?.availabilitySummaryKey
                if (key == null) c.encodeNil("hrvMeasure") else c.encode(key, "hrvMeasure")
            }
        }
    }

    companion object {
        /** Assumed where the server gives no reason. */
        const val unreportedReason = "general"

        /** Every reader of the slice sends this one. */
        val request: APIRequest<MeasurementAvailabilityDTO>
            get() = APIRequest.get<MeasurementAvailabilityDTO>("/api/analytics", query = listOf("slice" to "summaries"))
    }
}
