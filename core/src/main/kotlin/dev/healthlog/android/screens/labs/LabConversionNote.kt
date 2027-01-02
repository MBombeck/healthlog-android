package dev.healthlog.android.screens.labs

import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.models.labs.LabResultDetailDTO
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.services.vision.LabReportParser
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/**
 * A reading that was entered in another unit. The server converts it and keeps
 * what was printed; both are shown as it sent them, and nothing is worked out here.
 */
data class LabConversion(val converted: Boolean?, val sourceValue: Double?, val sourceUnit: String?, val printedReferenceText: String?) {
    constructor(row: LabResultDTO) : this(row.converted, row.sourceValue, row.sourceUnit, row.printedReferenceText)
    constructor(detail: LabResultDetailDTO) : this(detail.converted, detail.sourceValue, detail.sourceUnit, detail.printedReferenceText)

    /** "converted from 5.4 mmol/L", only for one the server converted. */
    val convertedLine: String?
        get() = sourceValue?.takeIf { converted == true }?.let { localized("labs.conversion.from %@", LabUnit.appending(sourceUnit, to = RecordedNumber.text(it))) }

    /** "Printed range: 3.9 to 5.5 mmol/L" */
    val printedRangeLine: String?
        get() = printedReferenceText?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }?.let { localized("labs.conversion.printedRange %@", it) }

    val lines: List<String> get() = listOfNotNull(convertedLine, printedRangeLine)
}

/** The printed unit as it is sent beside a marker: left out when it is the marker's own. */
object LabPrintedUnit {
    fun sent(printed: String, markerUnit: String?): String? =
        printed.trimmingWhitespaces().takeIf { it.isNotEmpty() && it != markerUnit?.trimmingWhitespaces() }

    /** What a number goes out with: the printed unit, else the marker's as the form showed it. So a marker that changed its unit meanwhile does not take the number in the new one. */
    fun stated(printed: String, markerUnit: String?): String? =
        if (LabUnit.isUnity(markerUnit)) null else printed.trimmingWhitespaces().ifEmpty { markerUnit?.trimmingWhitespaces() }?.ifEmpty { null }

    /**
     * A result in words as it is saved. The server keeps no unit beside a text, so a
     * bound printed in another unit than that of its marker carries it along:
     * "< 0,5 mmol/l", never a bare "< 0,5" under a marker in mg/dL.
     */
    fun sentText(text: String, printed: String, markerUnit: String?): String {
        val unit = printed.trimmingWhitespaces()
        return if (!isBound(text) || unit.isEmpty() || LabUnit.sameSpelling(unit, markerUnit.orEmpty())) text else "$text $unit"
    }

    /** "< 0,5": a number in all but its shape. */
    fun isBound(text: String): Boolean {
        val tokens = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return tokens.isNotEmpty() && LabReportParser.comparatorResult(tokens, at = 0)?.nextIndex == tokens.size
    }
}
