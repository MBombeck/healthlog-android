package dev.healthlog.android.screens.medications

import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.models.InventorySanity
import dev.healthlog.android.models.MedicationSupplySummary
import dev.healthlog.android.models.ServerName
import dev.healthlog.android.util.localized

/**
 * The rules of the supply. The two totals are the server's: the doses left,
 * counted slot by slot, and the days they last. Neither is computed again here;
 * null is unknown and never 0.
 */
object MedicationInventorySection {
    /** Nothing to show but the line that says so. */
    fun isEmpty(stockDosesRemaining: Int?, summary: MedicationSupplySummary?, itemCount: Int): Boolean =
        itemCount == 0 && summaryLine(stockDosesRemaining, summary) == SummaryLine.Unknown

    /** What the headline can honestly say. */
    sealed interface SummaryLine {
        data object Unknown : SummaryLine
        data class Remaining(val doses: String) : SummaryLine
        data class RemainingOfTotal(val doses: String, val total: String) : SummaryLine
    }

    /** A figure that is missing leaves its part of the sentence out, instead of a dash in it. */
    fun summaryLine(stockDosesRemaining: Int?, summary: MedicationSupplySummary?): SummaryLine {
        val remaining = remainingDoseString(stockDosesRemaining)
        if (remaining == InventorySanity.placeholder) return SummaryLine.Unknown
        val capacity = capacityDoseString(summary)
        val total = summary?.dosesTotal
        if (total == null || total <= 0 || capacity == InventorySanity.placeholder) return SummaryLine.Remaining(remaining)
        return SummaryLine.RemainingOfTotal(remaining, capacity)
    }

    fun capacityDoseString(summary: MedicationSupplySummary?): String =
        if (summary == null) InventorySanity.placeholder else doseString(summary.dosesTotal, unitsPerDose = 1.0)

    /** Null when there are none to mention. */
    fun expiredUnitsString(summary: MedicationSupplySummary?): String? {
        val units = summary?.expiredUnits ?: return null
        if (units <= 0 || InventorySanity.validUnits(units) == null) return null
        return doseString(units, unitsPerDose = 1.0)
    }

    /** 0 is an answer: tracked, and used up. */
    fun remainingDoseString(stockDosesRemaining: Int?): String =
        stockDosesRemaining?.let { InventorySanity.validCount(it) }?.toString() ?: InventorySanity.placeholder

    /**
     * Whether the days are few enough to show. This only filters the server's
     * number; the row on the page and the alert both ask here. Without a
     * threshold the alert is off and nothing shows.
     */
    fun runwayWithinThreshold(serverRunwayDays: Int?, threshold: Int?): Int? {
        if (threshold == null || serverRunwayDays == null) return null
        return InventorySanity.validCount(serverRunwayDays)?.takeIf { it <= threshold }
    }

    fun doseString(units: Double?, unitsPerDose: Double): String {
        // A count that cannot be is shown as unknown, never as 0.
        val validUnits = units?.let { InventorySanity.validUnits(it) } ?: return InventorySanity.placeholder
        val divisor = if (unitsPerDose.isFinite() && unitsPerDose > 0) unitsPerDose else 1.0
        val doses = InventorySanity.validUnits(validUnits / divisor) ?: return InventorySanity.placeholder
        return if (doses % 1.0 == 0.0) doses.toLong().toString() else HLValueFormat.number(doses, fractionDigits = 0..1)
    }

    /** A state of a newer server reads as words. */
    fun stateLabel(state: String): String = when (state) {
        "ACTIVE" -> localized("med.inventory.state.active")
        "IN_USE" -> localized("med.inventory.state.in_use")
        "EXPIRED" -> localized("med.inventory.state.expired")
        "USED_UP" -> localized("med.inventory.state.used_up")
        else -> ServerName.readable(state)
    }
}
