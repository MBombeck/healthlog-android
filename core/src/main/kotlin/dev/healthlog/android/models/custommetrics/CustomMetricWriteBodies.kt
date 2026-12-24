package dev.healthlog.android.models.custommetrics

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.records.encode
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import kotlinx.serialization.Serializable

/**
 * `POST /api/custom-metrics`. A name that was deleted brings the metric back
 * with its values, so a new one may have a history. [correlationEnabled] is
 * always said: it is a consent, and the server must not guess it.
 */
@Serializable
data class CustomMetricCreate(
    val name: String,
    val unit: String,
    val targetLow: Double? = null,
    val targetHigh: Double? = null,
    val decimals: Int? = null,
    val description: String? = null,
    val correlationEnabled: Boolean = false,
)

/** `PATCH /api/custom-metrics/{id}`. Four fields can be left alone, set, or cleared. */
@Serializable(with = CustomMetricPatch.Serializer::class)
data class CustomMetricPatch(
    val name: String? = null,
    val unit: String? = null,
    val targetLow: RecordPatchField<Double> = RecordPatchField.Unchanged,
    val targetHigh: RecordPatchField<Double> = RecordPatchField.Unchanged,
    val decimals: RecordPatchField<Int> = RecordPatchField.Unchanged,
    val description: RecordPatchField<String> = RecordPatchField.Unchanged,
    val correlationEnabled: Boolean? = null,
) {
    internal object Serializer : HandWrittenCodable<CustomMetricPatch>("CustomMetricPatch") {
        override fun init(c: KeyedDecodingContainer) = CustomMetricPatch(
            name = c.decodeIfPresent<String>("name"),
            unit = c.decodeIfPresent<String>("unit"),
            targetLow = RecordPatchField.decode(from = c, forKey = "targetLow"),
            targetHigh = RecordPatchField.decode(from = c, forKey = "targetHigh"),
            decimals = RecordPatchField.decode(from = c, forKey = "decimals"),
            description = RecordPatchField.decode(from = c, forKey = "description"),
            correlationEnabled = c.decodeIfPresent<Boolean>("correlationEnabled"),
        )

        override fun encode(value: CustomMetricPatch, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.name, "name")
            c.encodeIfPresent(value.unit, "unit")
            value.targetLow.encode(into = c, forKey = "targetLow")
            value.targetHigh.encode(into = c, forKey = "targetHigh")
            value.decimals.encode(into = c, forKey = "decimals")
            value.description.encode(into = c, forKey = "description")
            c.encodeIfPresent(value.correlationEnabled, "correlationEnabled")
        }
    }

    companion object {
        /** The editor shows every field, so an empty one was emptied. */
        fun fullEdit(
            name: String,
            unit: String,
            targetLow: Double?,
            targetHigh: Double?,
            decimals: Int?,
            description: String?,
            correlationEnabled: Boolean,
        ): CustomMetricPatch = CustomMetricPatch(
            name = name, unit = unit, targetLow = setOrClear(targetLow), targetHigh = setOrClear(targetHigh), decimals = setOrClear(decimals),
            description = setOrClear(description), correlationEnabled = correlationEnabled,
        )
    }
}

private fun <Value : Any> setOrClear(value: Value?): RecordPatchField<Value> = value?.let { RecordPatchField.Set(it) } ?: RecordPatchField.Clear

/** `POST /api/custom-metrics/{id}/entries`. The server adds the unit of now. */
@Serializable
data class CustomMetricEntryCreate(val value: Double, val measuredAt: String, val note: String? = null)

/** `PATCH /api/custom-metrics/{id}/entries/{entryId}`. Only the note can be cleared. */
@Serializable(with = CustomMetricEntryPatch.Serializer::class)
data class CustomMetricEntryPatch(
    val value: Double? = null,
    val measuredAt: String? = null,
    val note: RecordPatchField<String> = RecordPatchField.Unchanged,
) {
    internal object Serializer : HandWrittenCodable<CustomMetricEntryPatch>("CustomMetricEntryPatch") {
        override fun init(c: KeyedDecodingContainer) = CustomMetricEntryPatch(
            value = c.decodeIfPresent<Double>("value"),
            measuredAt = c.decodeIfPresent<String>("measuredAt"),
            note = RecordPatchField.decode(from = c, forKey = "note"),
        )

        override fun encode(value: CustomMetricEntryPatch, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.value, "value")
            c.encodeIfPresent(value.measuredAt, "measuredAt")
            value.note.encode(into = c, forKey = "note")
        }
    }

    companion object {
        fun fullEdit(value: Double, measuredAt: String, note: String?): CustomMetricEntryPatch =
            CustomMetricEntryPatch(value = value, measuredAt = measuredAt, note = setOrClear(note))
    }
}
