package dev.healthlog.android.models.labs

import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.records.encode
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.util.Locale
import kotlinx.serialization.Serializable

/**
 * `POST /api/labs`. Either [value] or [valueText], never both. With a
 * [biomarkerId] the server fills in name, unit and range.
 */
@Serializable
data class LabResultCreate(
    val biomarkerId: String? = null,
    val panel: String? = null,
    val analyte: String? = null,
    val value: Double? = null,
    val valueText: String? = null,
    val unit: String? = null,
    val referenceLow: Double? = null,
    val referenceHigh: Double? = null,
    val takenAt: String,
    val note: String? = null,
    /** "OCR" for a reading from a scanned report. Null is one entered by hand. */
    val source: String? = null,
    /** The visit the result is filed against. The server drops one it does not find and still saves the result. */
    val encounterId: String? = null,
)

/**
 * `PUT /api/labs/{id}`. What is not named stays. Four fields can also be
 * cleared; an emptied field sent as "nothing" would come back with the next read.
 */
@Serializable(with = LabResultPatch.Serializer::class)
data class LabResultPatch(
    val panel: RecordPatchField<String> = RecordPatchField.Unchanged,
    val analyte: String? = null,
    val value: Double? = null,
    val valueText: String? = null,
    val unit: String? = null,
    val referenceLow: RecordPatchField<Double> = RecordPatchField.Unchanged,
    val referenceHigh: RecordPatchField<Double> = RecordPatchField.Unchanged,
    val takenAt: String? = null,
    val note: RecordPatchField<String> = RecordPatchField.Unchanged,
) {
    internal object Serializer : HandWrittenCodable<LabResultPatch>("LabResultPatch") {
        override fun init(c: KeyedDecodingContainer) = LabResultPatch(
            panel = RecordPatchField.decode(from = c, forKey = "panel"),
            analyte = c.decodeIfPresent<String>("analyte"),
            value = c.decodeIfPresent<Double>("value"),
            valueText = c.decodeIfPresent<String>("valueText"),
            unit = c.decodeIfPresent<String>("unit"),
            referenceLow = RecordPatchField.decode(from = c, forKey = "referenceLow"),
            referenceHigh = RecordPatchField.decode(from = c, forKey = "referenceHigh"),
            takenAt = c.decodeIfPresent<String>("takenAt"),
            note = RecordPatchField.decode(from = c, forKey = "note"),
        )

        override fun encode(value: LabResultPatch, c: KeyedEncodingContainer) {
            value.panel.encode(into = c, forKey = "panel")
            c.encodeIfPresent(value.analyte, "analyte")
            c.encodeIfPresent(value.value, "value")
            c.encodeIfPresent(value.valueText, "valueText")
            c.encodeIfPresent(value.unit, "unit")
            value.referenceLow.encode(into = c, forKey = "referenceLow")
            value.referenceHigh.encode(into = c, forKey = "referenceHigh")
            c.encodeIfPresent(value.takenAt, "takenAt")
            value.note.encode(into = c, forKey = "note")
        }
    }
}

/** A text field of an editor: blank clears, anything else sets. */
fun RecordPatchField.Companion.fromEditor(text: String): RecordPatchField<String> {
    val trimmed = text.trimmingWhitespacesAndNewlines()
    return if (trimmed.isEmpty()) RecordPatchField.Clear else RecordPatchField.Set(trimmed)
}

/** A number field: blank clears. What is no number changes nothing, a typing error must not delete a limit. */
fun RecordPatchField.Companion.fromEditor(text: String, parse: (String) -> Double?): RecordPatchField<Double> {
    val trimmed = text.trimmingWhitespacesAndNewlines()
    if (trimmed.isEmpty()) return RecordPatchField.Clear
    return parse(trimmed)?.let { RecordPatchField.Set(it) } ?: RecordPatchField.Unchanged
}

/** `POST /api/biomarkers` */
@Serializable
data class BiomarkerCreate(
    val name: String,
    val unit: String,
    val lowerBound: Double? = null,
    val upperBound: Double? = null,
    val context: String? = null,
    val panel: String? = null,
)

/** `PUT /api/biomarkers/{id}`, by the same rule as [LabResultPatch]. */
@Serializable(with = BiomarkerPatch.Serializer::class)
data class BiomarkerPatch(
    val name: String? = null,
    val unit: String? = null,
    val lowerBound: RecordPatchField<Double> = RecordPatchField.Unchanged,
    val upperBound: RecordPatchField<Double> = RecordPatchField.Unchanged,
    val context: RecordPatchField<String> = RecordPatchField.Unchanged,
    val panel: RecordPatchField<String> = RecordPatchField.Unchanged,
    val hidden: Boolean? = null,
    /** The whole list, 0 to 50. Null leaves it alone. */
    val aliases: List<String>? = null,
    /** The whole list, 0 to 10. Null leaves it alone. */
    val units: List<BiomarkerUnitFactor>? = null,
    /** What the bounds are in and the factors point into, see [LabUnit.ofNumbers]. Goes along with either, never alone. */
    val numbersUnit: String? = null,
) {
    internal object Serializer : HandWrittenCodable<BiomarkerPatch>("BiomarkerPatch") {
        override fun init(c: KeyedDecodingContainer) = BiomarkerPatch(
            name = c.decodeIfPresent<String>("name"),
            unit = c.decodeIfPresent<String>("unit"),
            lowerBound = RecordPatchField.decode(from = c, forKey = "lowerBound"),
            upperBound = RecordPatchField.decode(from = c, forKey = "upperBound"),
            context = RecordPatchField.decode(from = c, forKey = "context"),
            panel = RecordPatchField.decode(from = c, forKey = "panel"),
            hidden = c.decodeIfPresent<Boolean>("hidden"),
            aliases = c.decodeIfPresent<List<String>>("aliases"),
            units = c.decodeIfPresent<List<BiomarkerUnitFactor>>("units"),
            numbersUnit = c.decodeIfPresent<String>("numbersUnit"),
        )

        override fun encode(value: BiomarkerPatch, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.name, "name")
            c.encodeIfPresent(value.unit, "unit")
            value.lowerBound.encode(into = c, forKey = "lowerBound")
            value.upperBound.encode(into = c, forKey = "upperBound")
            value.context.encode(into = c, forKey = "context")
            value.panel.encode(into = c, forKey = "panel")
            c.encodeIfPresent(value.hidden, "hidden")
            c.encodeIfPresent(value.aliases, "aliases")
            c.encodeIfPresent(value.units, "units")
            c.encodeIfPresent(value.numbersUnit, "numbersUnit")
        }
    }
}

/** A reading as every place writes it: the number with its unit, else the words, else a dash. */
object LabValueDisplay {
    const val absentPlaceholder = "—"

    /** [printed] is what the report said when the server converted the value. */
    fun text(value: Double?, valueText: String?, unit: String, printed: Double? = null, locale: Locale = Locale.getDefault()): String {
        if (value != null) return LabUnit.appending(unit, to = RecordedNumber.text(value, printed = printed, locale = locale))
        return if (valueText.isNullOrEmpty()) absentPlaceholder else valueText
    }
}

val LabResultDTO.displayValue: String
    get() = LabValueDisplay.text(value = value, valueText = valueText, unit = unit, printed = sourceValue)

val LabResultDetailDTO.displayValue: String
    get() = LabValueDisplay.text(value = value, valueText = valueText, unit = unit, printed = sourceValue)

/** `POST /api/labs/restore`, 1 to 200 ids. */
@Serializable
data class RestoreLabResultsRequest(val ids: List<String>)
