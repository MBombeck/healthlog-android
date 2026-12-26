package dev.healthlog.android.services.thresholdnudge

import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.models.labs.displayValue
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized

/**
 * What the notice says: the reading, the range it is out of, and that this is no
 * medical advice. It never judges, advises or calms down, and no notice never
 * means that all is well.
 */
data class ThresholdNudgeContent(val title: String, val body: String, val deepLink: String?) {
    /** The bounds the reading is out of. [isBelow] is the word of the server. */
    data class Bounded(val low: Double?, val high: Double?, val isBelow: Boolean)

    companion object {
        /** Null where there is nothing to state: in the range, not judged, no number, or no bound on that side. A range is never made up. */
        fun boundedValue(`for`: LabResultDTO): Bounded? {
            if (`for`.value == null) return null
            return when (`for`.rangeStatus) {
                LabRangeStatus.inRange, LabRangeStatus.unknown -> null
                LabRangeStatus.below -> `for`.referenceLow?.let { Bounded(it, `for`.referenceHigh, isBelow = true) }
                LabRangeStatus.above -> `for`.referenceHigh?.let { Bounded(`for`.referenceLow, it, isBelow = false) }
            }
        }

        operator fun invoke(lab: LabResultDTO): ThresholdNudgeContent {
            val bounded = boundedValue(lab)
            // As the page of the laboratory prints it, with every digit it was recorded with.
            val valueText = lab.displayValue
            val rangeText = formatRange(bounded?.low, bounded?.high)
            val factual = if (bounded?.isBelow == true) {
                localized("threshold.nudge.body.below %@ %@ %@", lab.analyte, valueText, rangeText)
            } else {
                localized("threshold.nudge.body.above %@ %@ %@", lab.analyte, valueText, rangeText)
            }
            // The one place that says it every time: a notification is read outside of the app.
            return ThresholdNudgeContent(localized("threshold.nudge.title"), factual + "\n" + localized("threshold.nudge.disclaimer"), deepLink = "healthlog://labs")
        }

        /** Only the bounds there are, and not rounded: "≤ 0.014" never reads "≤ 0". */
        fun formatRange(low: Double?, high: Double?): String = when {
            low != null && high != null -> HLNumberFormat.range(RecordedNumber.limitText(low), RecordedNumber.limitText(high))
            low != null -> localized("threshold.nudge.range.atLeast %@", RecordedNumber.limitText(low))
            high != null -> localized("threshold.nudge.range.atMost %@", RecordedNumber.limitText(high))
            else -> ""
        }
    }
}

// omitted: formatValue, unit: the reading is printed by LabResultDTO.displayValue, as iOS 1.8.0 (365) does
