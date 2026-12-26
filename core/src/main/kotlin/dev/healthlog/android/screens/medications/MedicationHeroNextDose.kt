package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.ComplianceCurrentDose
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationDoseHistoryRow
import dev.healthlog.android.models.MedicationDoseHistoryStatus
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.models.saysNoReminders
import dev.healthlog.android.models.shownDose
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import dev.healthlog.android.widgetshared.MedicationDosePhase
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/** The rules of the head of a medication's page. What it draws stands in the feature module, under the same name. */
object MedicationHeroSection {
    /** The newest of the medication's own `lastTakenAt` and what the history shows. */
    fun lastTaken(lastTakenAt: Instant?, latestHistoryTake: Instant?): Instant? = listOfNotNull(lastTakenAt, latestHistoryTake).maxOrNull()

    /** The newest dose taken in the ledger, or without one in the pages of intakes. Never a skipped or missed one. */
    fun latestTake(ledger: List<MedicationDoseHistoryRow>?, intakes: List<PaginatedIntakeEvent>): Instant? {
        if (ledger != null) {
            return ledger.mapNotNull { row ->
                when (row.status) {
                    MedicationDoseHistoryStatus.takenOnTime, MedicationDoseHistoryStatus.takenLate, MedicationDoseHistoryStatus.adHoc ->
                        row.intake?.takenAt ?: row.at
                    else -> null
                }
            }.maxOrNull()
        }
        return intakes.filter { !it.skipped }.mapNotNull { it.takenAt }.maxOrNull()
    }

    /** The dose, and in the same line that it does not remind, where the server sends no reminders for it. */
    fun subtitle(medication: Medication): String {
        if (!medication.saysNoReminders) return medication.shownDose
        val dose = medication.shownDose.trim()
        return if (dose.isEmpty()) localized("med.hero.noReminders") else localized("med.hero.dose.noReminders %@", dose)
    }

    /**
     * The next dose is the server's where it sends one:
     *
     * 1. `nextDueAt` while it lies ahead, or behind with `nextDueOverdue`.
     * 2. Behind without the flag it is the open slot inside its window. The
     *    `currentDose` of the compliance block names the same one and is the
     *    fresher read once the dose was settled, so it goes first.
     * 3. Else the plan as this device reads it.
     */
    fun nextDose(
        medication: Medication,
        currentDose: ComplianceCurrentDose?,
        timeZone: ZoneId,
        now: Instant,
        serverNamesDose: Boolean = MedicationCapabilities.isOpen(MedicationCapability.currentDoseOpenSlot, UserDefaults.standard),
    ): Instant? {
        val due = medication.nextDueAt
        if (due != null && (due > now || medication.hasOpenOverdueDose)) return due
        if (serverNamesDose) (currentDose?.targetAt ?: due)?.let { return it }
        return MedicationCard.computeNextDose(medication, timeZone, now)
    }

    // MARK: MedicationHeroNextDose.swift

    enum class NextWording {
        /** Day and time, nothing else. */
        plain,

        /** Its window is open. */
        due,

        /** Its window has closed and the dose can still be taken. */
        overdue,
    }

    /**
     * "Overdue" is the server's word, never `nextDueAt < now`: first the state
     * it resolved for this slot, moved along its own instants, so a page that
     * stands open turns in time; without one the medication's own slot, behind
     * with `nextDueOverdue` overdue and without it due.
     */
    fun nextWording(slot: Instant, medication: Medication, currentDose: ComplianceCurrentDose?, now: Instant): NextWording {
        val target = currentDose?.targetAt
        if (target != null && isSameSlot(target, slot)) {
            return when (livePhase(currentDose, now)) {
                MedicationDosePhase.due -> NextWording.due
                MedicationDosePhase.overdue -> NextWording.overdue
                else -> NextWording.plain
            }
        }
        val due = medication.nextDueAt
        if (slot > now || due == null || !isSameSlot(due, slot)) return NextWording.plain
        return if (medication.hasOpenOverdueDose) NextWording.overdue else NextWording.due
    }

    private fun isSameSlot(lhs: Instant, rhs: Instant): Boolean = abs(lhs.timeIntervalSince(rhs)) <= 60

    /** Where an open dose stands at [now]. A settled one, and one without all three instants, keeps the word of the server. */
    fun livePhase(dose: ComplianceCurrentDose, now: Instant): MedicationDosePhase? {
        val resolved = MedicationDosePhase.of(dose.state, dose.takenLate) ?: return null
        val dueAt = dose.dueAt
        val overdueSince = dose.overdueSince
        val missedAfter = dose.missedAfter
        if (!resolved.isUpcomingOrDue || dueAt == null || overdueSince == null || missedAfter == null) return resolved
        return when {
            now > missedAfter -> MedicationDosePhase.missed
            now < dueAt -> MedicationDosePhase.pending
            now <= overdueSince -> MedicationDosePhase.due
            else -> MedicationDosePhase.overdue
        }
    }
}
