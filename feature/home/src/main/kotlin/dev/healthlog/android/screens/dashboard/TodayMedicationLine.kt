package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.models.ComplianceCurrentDose
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationNextDose
import dev.healthlog.android.screens.medications.MedicationDetailDoseActions
import dev.healthlog.android.screens.medications.MedicationHeroSection
import dev.healthlog.android.stores.MedicationTodayState
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.settledDoses
import dev.healthlog.android.stores.tapDose
import dev.healthlog.android.stores.todayState
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.widgetshared.MedicationDosePhase
import java.time.Instant

/**
 * What "To do today" says about the medications: the next dose by name, not a
 * count. Built from the state the server resolved, never from the clock of the
 * phone against a schedule.
 */
sealed interface TodayMedicationLine {
    data class Due(val name: String, val at: Instant, val openToday: Int) : TodayMedicationLine

    /** Past its window and still to be taken. */
    data class Overdue(val name: String, val since: Instant, val openToday: Int) : TodayMedicationLine
    data object AllTaken : TodayMedicationLine

    /** Nothing planned today or nothing known yet: the words of the server stand. */
    data object None : TodayMedicationLine

    /** One medication as the line reads it. */
    data class Candidate(
        val name: String,
        val currentDose: ComplianceCurrentDose?,
        val nextDueAt: Instant?,
        val nextDueOverdue: Boolean,
        val medicationId: String? = null,
    )

    /** The words, null for [None]. How many are open is said only while more than one is. */
    fun text(time: (Instant) -> String = { HLTimeFormat.time(it, UserDefaults.standard) }): String? = when (this) {
        is Due -> withRest(localized("daily.morning.toDo.medication.dueAt %@ %@", name, time(at)), openToday)
        is Overdue -> withRest(localized("daily.morning.toDo.medication.overdueSince %@ %@", name, time(since)), openToday)
        AllTaken -> localized("daily.morning.toDo.medication.allTaken")
        None -> null
    }

    private data class Slot(val candidate: Candidate, val time: Instant, val overdue: Boolean)

    companion object {
        /** An overdue dose comes first, the earliest one, else the earliest that is due or coming. */
        fun resolve(candidates: List<Candidate>, state: MedicationTodayState, now: Instant): TodayMedicationLine {
            val count = (state as? MedicationTodayState.Confirmed)?.count?.takeIf { it.scheduled > 0 } ?: return None
            if (count.open <= 0) return AllTaken
            val slot = pick(candidates, now) ?: return None
            return if (slot.overdue) Overdue(slot.candidate.name, slot.time, count.open) else Due(slot.candidate.name, slot.time, count.open)
        }

        /** The medication the line names, by the same choice, so "Taken" takes the dose the row shows. */
        fun medicationId(candidates: List<Candidate>, state: MedicationTodayState, now: Instant): String? {
            val count = (state as? MedicationTodayState.Confirmed)?.count ?: return null
            if (count.scheduled <= 0 || count.open <= 0) return null
            return pick(candidates, now)?.candidate?.medicationId
        }

        private fun pick(candidates: List<Candidate>, now: Instant): Slot? {
            val slots = candidates.mapNotNull { slot(it, now) }
            return slots.filter { it.overdue }.minByOrNull { it.time } ?: slots.minByOrNull { it.time }
        }

        /** The open dose the server resolved, else the medication's own slot. */
        private fun slot(of: Candidate, now: Instant): Slot? {
            val dose = of.currentDose
            val target = dose?.targetAt
            if (target != null) {
                when (MedicationHeroSection.livePhase(dose, now = now)) {
                    MedicationDosePhase.overdue -> return Slot(of, dose.overdueSince ?: target, overdue = true)
                    MedicationDosePhase.due, MedicationDosePhase.pending -> return Slot(of, target, overdue = false)
                    else -> Unit
                }
            }
            val due = of.nextDueAt ?: return null
            return Slot(of, due, overdue = of.nextDueOverdue && due <= now)
        }

        private fun withRest(line: String, open: Int): String = if (open > 1) localized("daily.morning.toDo.medication.withRest %@ %lld", line, open) else line
    }
}

/** The medications with an open dose today, with what the server said about their next one. */
val MedicationsStore.todayMedicationCandidates: List<TodayMedicationLine.Candidate>
    get() {
        val count = (todayState as? MedicationTodayState.Confirmed)?.count ?: return emptyList()
        val settled = settledDoses()
        val now = HLClock.now()
        return medications.filter { it.id in count.openMedicationIds }.map { medication ->
            val currentDose = complianceCardSnapshots[medication.id]?.currentDose
            TodayMedicationLine.Candidate(
                name = medication.name,
                currentDose = currentDose,
                nextDueAt = MedicationNextDose.next(medication, currentDose = currentDose, settled = settled, timeZone = profileTimeZone, now = now),
                nextDueOverdue = medication.hasOpenOverdueDose,
                medicationId = medication.id,
            )
        }
    }

fun MedicationsStore.todayMedicationLine(now: Instant = HLClock.now()): TodayMedicationLine =
    TodayMedicationLine.resolve(todayMedicationCandidates, todayState, now)

/** The dose "Taken" takes. Null where that is more than one step (an injection asks for its site), then the sheet opens. */
fun MedicationsStore.nextTakeableDose(now: Instant = HLClock.now()): MedicationIntake? {
    val id = TodayMedicationLine.medicationId(todayMedicationCandidates, todayState, now) ?: return null
    val medication = medications.firstOrNull { it.id == id } ?: return null
    if (!MedicationDetailDoseActions.offersActions(medication) || medication.injectionSiteCaptureEnabled) return null
    return tapDose(medication, now = now).recorded?.takeIf { it.id.isNotEmpty() }
}
