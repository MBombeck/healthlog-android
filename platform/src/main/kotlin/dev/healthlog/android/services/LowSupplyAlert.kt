package dev.healthlog.android.services

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.tracksIntake
import dev.healthlog.android.screens.medications.MedicationInventorySection
import dev.healthlog.android.screens.medications.MedicationLowStockTrigger
import dev.healthlog.android.stores.LowStockRunwayPrefStore

/** Says once that a supply runs low, not again every day while it drains, and anew after it was filled up. */
object LowSupplyAlert {
    /** What is noted for a medication that is low by the minimum of the person alone: the days, once they are few, are still said. */
    private const val byMinimum = -1

    /** Never warned, or the supply has grown since and shrunk again. */
    fun shouldAlert(runwayDays: Int, lastAlertedDays: Int?): Boolean = lastAlertedDays == null || runwayDays > lastAlertedDays

    /** The day count and the threshold are the server's own, so this and its push never disagree. Answers what was said now. */
    fun reconcile(medications: List<Medication>, alerted: Map<String, Int>, notification: DoseNotification): Map<String, Int> {
        val low = medications.filter { it.active && it.tracksIntake }.mapNotNull { medication ->
            val threshold = MedicationLowStockTrigger.triggerDays(medication, floor = LowStockRunwayPrefStore.days(), accountLeadDays = LowStockRunwayPrefStore.leadDays())
            val days = MedicationInventorySection.runwayWithinThreshold(medication.runwayDays, threshold = threshold)
            // The switch of the account is for both, a medication taken as needed has no days at all.
            val isBelowMinimum = medication.belowMinimumStock == true && LowStockRunwayPrefStore.days() != null
            (days ?: byMinimum.takeIf { isBelowMinimum })?.let { medication to it }
        }
        val lowIDs = low.map { it.first.id }
        alerted.keys.filter { it !in lowIDs }.forEach(notification::withdrawLowSupply)
        return low.mapNotNull { (medication, days) ->
            val last = alerted[medication.id]
            when {
                last != null && (days == byMinimum || !shouldAlert(days, last)) -> medication.id to last
                // Not said, so it is said once notifications are on.
                !notification.isAllowed(NotificationChannels.lowSupply) -> null
                else -> {
                    notification.showLowSupply(medication, days.takeIf { it != byMinimum })
                    medication.id to days
                }
            }
        }.toMap()
    }
}
