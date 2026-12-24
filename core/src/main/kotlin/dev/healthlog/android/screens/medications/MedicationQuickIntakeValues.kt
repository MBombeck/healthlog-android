package dev.healthlog.android.screens.medications

import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationWindowStatus
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.models.countsAsActive
import dev.healthlog.android.models.offersIntakeActions
import dev.healthlog.android.services.MedicationServerResolvedSlots
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.widgetshared.MedicationDosePhase
import java.text.Collator
import java.time.Instant
import java.time.ZoneId

/** A dose with the medication it belongs to. Two are the same when the dose is. */
class IntakeOption(val intake: MedicationIntake, val medication: Medication) {
    val id: String get() = intake.id

    /** The time of the dose in the account's format. */
    val scheduledTimeString: String get() = HLTimeFormat.time(intake.scheduledAt, UserDefaults.standard)

    override fun equals(other: Any?): Boolean = other is IntakeOption && other.intake.id == intake.id
    override fun hashCode(): Int = intake.id.hashCode()
}

/** What the capture sheet offers: what is due, what is taken as needed, and what comes later today. */
data class MedicationQuickIntakeOptions(
    /** Open doses whose time has come, the earliest first. */
    val due: List<IntakeOption>,
    /** They have no time to be due at. */
    val asNeeded: List<Medication>,
    /** Open doses of today whose time has not come. Named, not offered. */
    val later: List<IntakeOption> = emptyList(),
) {
    val isEmpty: Boolean get() = due.isEmpty() && asNeeded.isEmpty()

    companion object {
        fun resolve(
            medications: List<Medication>,
            intakes: List<MedicationIntake>,
            now: Instant,
            timeZone: ZoneId = HLClock.zone(),
        ): MedicationQuickIntakeOptions {
            val calendar = MedicationDueRule.calendar(timeZone)
            val pending = intakes
                .filter { it.status == IntakeStatus.pending }
                .sortedBy { it.scheduledAt }
                .mapNotNull { intake ->
                    val medication = medications.firstOrNull { it.id == intake.medicationId } ?: return@mapNotNull null
                    if (!medication.countsAsActive || !medication.offersIntakeActions) return@mapNotNull null
                    IntakeOption(intake, medication)
                }
            val serverState = MedicationServerResolvedSlots.isAvailable()
            val due = pending.filter { option ->
                val phase = if (serverState) MedicationDosePhase.of(option.intake.doseState?.state) else null
                if (phase != null) return@filter phase == MedicationDosePhase.due || phase == MedicationDosePhase.overdue
                MedicationDueRule.isDue(option.intake.scheduledAt, option.medication, now, calendar)
            }
            val dueIDs = due.map { it.id }.toSet()
            val later = pending.filter { it.id !in dueIDs }
            val dueMedicationIDs = due.map { it.medication.id }.toSet()
            val collator = Collator.getInstance().apply { strength = Collator.SECONDARY }
            val asNeeded = medications
                .filter { it.countsAsActive && it.asNeeded && it.offersIntakeActions && it.id !in dueMedicationIDs }
                .sortedWith { a, b -> collator.compare(a.name, b.name) }
            return MedicationQuickIntakeOptions(due = due, asNeeded = asNeeded, later = later)
        }
    }
}

/**
 * When a dose counts as due, one rule for the card, the list and the intake
 * sheet: from the start of its window on, in the account's zone.
 */
object MedicationDueRule {
    fun calendar(timeZone: ZoneId): Calendar = Calendar(timeZone)

    /**
     * From when on the dose is due: the wall-clock start of its window on its
     * day, or the time itself when no window names it.
     */
    fun dueFrom(scheduledAt: Instant, medication: Medication, calendar: Calendar): Instant {
        val slot = TimeOfDay(calendar.hour(scheduledAt), calendar.minute(scheduledAt))
        val slotMinutes = slot.hour * 60 + slot.minute
        val bands = medication.schedule.entries.flatMap(MedicationWindowStatus::resolveDoseBands)
        val band = bands.firstOrNull { it.timeOfDay == slot }?.takeIf { it.startMinutes < slotMinutes } ?: return scheduledAt
        val start = calendar.dateBySettingTime(band.startMinutes / 60, band.startMinutes % 60, of = scheduledAt)
        return if (start <= scheduledAt) start else scheduledAt
    }

    fun isDue(scheduledAt: Instant, medication: Medication, now: Instant, calendar: Calendar): Boolean =
        dueFrom(scheduledAt, medication, calendar) <= now

    /**
     * The check on the card: every dose of today is taken or skipped, and at
     * least one was taken. A snoozed, missed or open one beside it is not done.
     */
    fun allDosesSettled(medicationId: String, todayIntakes: List<MedicationIntake>): Boolean {
        val doses = todayIntakes.filter { it.medicationId == medicationId }
        if (doses.none { it.status == IntakeStatus.taken }) return false
        return doses.all { it.status == IntakeStatus.taken || it.status == IntakeStatus.skipped }
    }
}
