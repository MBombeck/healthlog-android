package dev.healthlog.android.screens.labs

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLReadingHero
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.relativeTime
import dev.healthlog.android.designsystem.spoken
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabReferenceUnit
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.models.labs.LabValueDisplay
import dev.healthlog.android.util.localized

/** The newest reading of a marker on its reference range, with the earlier values as faint points. */
@Composable
fun BiomarkerLastMeasurementCard(latest: LabResultDTO, reference: LabReferenceUnit, previous: List<Double>, bounds: LabRangeScale.Bounds) = LabReadingHero(
    LabReadingHero.Reading(latest, reference), latest.rangeStatus,
    caption = BiomarkerLastMeasurementCard.takenCaption(latest.takenAt), conversion = LabConversion(latest), range = LabReadingHero.Range.of(latest, reference, bounds, previous),
)

object BiomarkerLastMeasurementCard {
    /** How long ago and when: a lab value can be months old, so its age comes first. */
    fun takenCaption(takenAt: String): String {
        val absolute = LabsDateFormat.labDate(takenAt)
        val date = LabsDateFormat.readingDate(takenAt) ?: return absolute
        return localized("biomarker.detail.taken.dated", HLDateFormat.relativeTime(date), absolute)
    }
}

/** A reading as the one large figure of its page: verdict at the top right, the range under the date. */
@Composable
fun LabReadingHero(reading: LabReadingHero.Reading, status: LabRangeStatus, caption: String, conversion: LabConversion, range: LabReadingHero.Range = LabReadingHero.Range()) {
    val (number, unit) = reading.parts
    val spoken = LabReadingHero.spoken(reading, status, caption, range)
    // One element for the reader, so that nothing is read twice.
    HLReadingHero(
        number, Modifier.clearAndSetSemantics { contentDescription = spoken }, unit = unit, date = caption,
        status = if (status.rowStatus == null) null else { { LabRangeBadge(status) } },
        details = {
            LabRangeScale.placement(reading.value, range.previous, range.low, range.high)?.let { LabRangeBar(it, accessibilityText = "", modifier = Modifier.padding(top = HLSpace.xs)) }
            LabConversionNote(conversion)
        },
    )
}

object LabReadingHero {
    /** What the reading says, as the server delivered it; [printed] is the figure of the report when the server converted it. */
    data class Reading(val value: Double?, val valueText: String?, val unit: String, val printed: Double?, val unitNote: String? = null) {
        constructor(row: LabResultDTO, reference: LabReferenceUnit) : this(row.value, row.valueText, row.unit, row.sourceValue, reference.missingNote(row))

        /** Figure and unit apart. Words have no unit, and the unity "1" never prints. */
        val parts: Pair<String, String?>
            get() = when {
                value != null -> RecordedNumber.text(value, printed = printed) to (LabUnit.suffix(unit) ?: unitNote)
                !valueText.isNullOrEmpty() -> valueText to unitNote
                else -> LabValueDisplay.absentPlaceholder to null
            }

        val spoken: String get() = listOfNotNull(LabValueDisplay.text(value, valueText, unit, printed = printed), unitNote).joinToString(", ")
    }

    data class Range(val low: Double? = null, val high: Double? = null, val previous: List<Double> = emptyList()) {
        companion object {
            /** A reading in another unit has no place on the range. */
            fun of(row: LabResultDTO, reference: LabReferenceUnit, bounds: LabRangeScale.Bounds, previous: List<Double> = emptyList()): Range =
                if (reference.covers(row)) Range(bounds.low, bounds.high, previous) else Range()
        }
    }

    internal fun spoken(reading: Reading, status: LabRangeStatus, caption: String, range: Range): String {
        val text = localized("biomarker.detail.lastMeasurement.a11y", reading.spoken, status.localizedLabel) + ", $caption"
        val reference = BiomarkerSeries.referenceText(range.low, range.high, reading.unit) ?: return text
        return "$text, ${localized("labs.detail.reference")} $reference"
    }
}

// inlined: referenceLow, referenceHigh: LabRangeScale.Bounds
