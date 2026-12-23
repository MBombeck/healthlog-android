package dev.healthlog.android.stores

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.screens.medications.ActiveMedicationsSection
import dev.healthlog.android.util.timeIntervalSince
import java.time.Duration
import java.time.Instant
import kotlin.math.abs

/**
 * Where a medication reminder lands: on the list, where the card offers Taken
 * and Skipped, scrolled to the dose and with it marked for a moment.
 *
 * Swift takes the parsed link. Here the reminder hands over what the link names.
 */
fun AppRouter.openMedicationsList(medicationId: String?, slot: Instant?, isHiddenFromMedicationsList: (String) -> Boolean = { false }) {
    selectedTab = AppRouter.TabIdentifier.meds
    medsPath.clear()
    if (medicationId == null) return
    // A hidden medication has no card. Its page has the same buttons.
    if (isHiddenFromMedicationsList(medicationId)) {
        medsPath += MedicationDetailRoute(medicationId)
        return
    }
    pendingMedicationLanding = MedicationReminderLanding(medicationId, slot, sequence = (pendingMedicationLanding?.sequence ?: 0) + 1)
}

/** The parked landing, once. */
fun AppRouter.consumeMedicationLanding(): MedicationReminderLanding? = pendingMedicationLanding.also { pendingMedicationLanding = null }

/** What one tap on a reminder asks of the list. [sequence] makes two taps on the same dose two requests. */
data class MedicationReminderLanding(
    val medicationId: String,
    /** The time of the reminder, null when the link names none. */
    val slot: Instant?,
    val sequence: Int,
) {
    companion object {
        /** Seconds. Closer than this, two times are one: the server stamps minutes, a reminder the second it came. */
        const val slotTolerance = 90.0

        /** How long the mark stays once the list has the cards. */
        val markDuration: Duration = Duration.ofSeconds(4)

        /**
         * The cards to mark, the topmost first: the reminder's own medication and
         * every other one with an open dose in the same slot. Without a slot it is
         * the one a tap on Taken would record.
         */
        fun markedIDs(medicationId: String, slot: Instant?, todayIntakes: List<MedicationIntake>, visibleOrder: List<String>, now: Instant): List<String> {
            val anchor = slot ?: ActiveMedicationsSection.resolveDispatchDose(medicationId, todayIntakes, now)?.scheduledAt
            val marked = mutableSetOf(medicationId)
            if (anchor != null) {
                todayIntakes
                    .filter { it.status == IntakeStatus.pending && abs(it.scheduledAt.timeIntervalSince(anchor)) <= slotTolerance }
                    .mapTo(marked) { it.medicationId }
            }
            return visibleOrder.filter { it in marked }
        }
    }
}

// omitted: openMedicationDetail: stands in AppRouter, without the parsed link
