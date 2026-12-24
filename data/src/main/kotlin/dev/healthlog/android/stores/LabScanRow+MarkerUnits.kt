package dev.healthlog.android.stores

import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.labs.BiomarkerUnitFactor
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.screens.labs.LabResultType
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.trimmingWhitespaces
import java.util.Locale

/** What a printed unit means that is not the marker's own. The server converts on saving; the review only says beforehand what will be stored. */
sealed interface LabScanUnitReading {
    /** The marker takes it with the factor of the person. [stored] is what will be stored, null while there is no number. */
    data class Converts(val factor: BiomarkerUnitFactor, val stored: Double?) : LabScanUnitReading

    /** The marker has no factor for it yet. The server may still know the pair; the review offers to add the unit. */
    data class NotTaken(val unit: String) : LabScanUnitReading
}

/** Null when there is nothing to say: a row in words, the marker's own unit, none, or a server that sends no further units. */
val LabScanRow.unitReading: LabScanUnitReading?
    get() {
        val markerUnit = markerUnit
        val markerUnits = markerUnits
        val printed = unit.trimmingWhitespaces()
        if (!isLinked || !requiresUnit || resultType != LabResultType.numeric || noUnit || markerUnit == null || markerUnits == null) return null
        if (LabUnit.isNoUnit(markerUnit) || printed.isEmpty() || BiomarkerUnitFactor.same(printed, markerUnit)) return null
        val match = BiomarkerUnitFactor.match(printed, `in` = markerUnits) ?: return LabScanUnitReading.NotTaken(printed)
        return LabScanUnitReading.Converts(match, stored = LocaleDecimalParser.parse(value)?.let { it * match.factor })
    }

/** "4,500 10³/µL": what will be stored, as a reader sees it. */
fun LabScanRow.Companion.storedText(value: Double, unit: String, locale: Locale = Locale.getDefault()): String =
    "${RecordedNumber.significantDigitsText(value, maximum = 6, locale = locale)} ${LabUnit.display(unit)}"
