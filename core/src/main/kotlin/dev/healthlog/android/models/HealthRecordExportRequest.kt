package dev.healthlog.android.models

import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** The body of `POST /api/export/health-record`. A field that is not set is left out and the server takes its own default. */
@Serializable(with = HealthRecordExportRequest.Serializer::class)
data class HealthRecordExportRequest(
    val format: ReportFormat,
    /** What is in has to be said; there is no "everything". */
    val selection: ReportSelection,
    val range: Range? = null,
    val locale: String? = null,
    val practiceName: String? = null,
    val includeCharts: Boolean? = null,
    /** Only for FHIR. Without it the region of the language decides. */
    val germanAtc: Boolean? = null,
    /** The visit whose open questions are printed, whatever the period is. */
    val encounterId: String? = null,
) {
    @Serializable
    data class Range(val startDate: String? = null, val endDate: String? = null, val days: Int? = null)

    internal object Serializer : HandWrittenCodable<HealthRecordExportRequest>("HealthRecordExportRequest") {
        override fun init(c: KeyedDecodingContainer): HealthRecordExportRequest =
            throw SerializationException("HealthRecordExportRequest is only written")

        override fun encode(value: HealthRecordExportRequest, c: KeyedEncodingContainer) {
            c.encode(value.format.rawValue, "format")
            c.encode(value.selection, "selection")
            c.encodeIfPresent(value.range, "range")
            c.encodeIfPresent(value.locale, "locale")
            c.encodeIfPresent(value.practiceName, "practiceName")
            c.encodeIfPresent(value.includeCharts, "includeCharts")
            c.encodeIfPresent(value.germanAtc, "germanAtc")
            c.encodeIfPresent(value.encounterId, "encounterId")
        }
    }
}

/** The one refusal of the export that has a way out of its own: ask the server what it knows, then once more. */
sealed class HealthRecordExportError : Exception() {
    data object UnknownLeaf : HealthRecordExportError() {
        private fun readResolve(): Any = UnknownLeaf
    }

    companion object {
        const val wireCode = "export.selection.unknown_leaf"

        /** Any other error comes back as it is. */
        fun mapped(error: Throwable): Throwable {
            if (error !is HLError.Server || error.status != 422) return error
            val says = error.code == wireCode || error.message == wireCode || error.message.startsWith("Unknown selection leaf")
            return if (says) UnknownLeaf else error
        }
    }
}

// inlined: Format: is ReportFormat
