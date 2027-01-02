package dev.healthlog.android.stores

import dev.healthlog.android.cache.MedicationDayKey
import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationNextDose
import dev.healthlog.android.models.MedicationSettledDose
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.widgetshared.ResolvedDose
import java.time.Instant

// What every surface reads about the next dose, see [MedicationNextDose]. The
// list keeps the server's `nextDueAt` as it was read, and a take in the outbox
// does not change it. So a card, a page and a widget read their medications
// here and never from the list itself. The reminders hold the slots that are
// settled themselves, see `LocalReminderFeed`.

/**
 * What this device knows to be settled, without a dose that is being taken back. Its note stands until the server or the
 * queue has the undo, five seconds without a connection, and laid over the list it showed the dose as taken again.
 */
internal fun MedicationsStore.knownDoses(): List<ResolvedDose> = resolvedDoseLedger.read().filterNot(::isBeingTakenBack)

private fun MedicationsStore.isBeingTakenBack(dose: ResolvedDose): Boolean = dose.writeKey != null && dose.writeKey in contract.undoingWriteKeys

/** Settled entries of the ledger no settled row of today carries. What the last answer supersedes is left out; what still waits counts. */
internal val MedicationsStore.ledgerOnlyResolvedDoses: List<ResolvedDose>
    get() = resolvedDoseLedger.entries(
        recordedAfter = doseConfirmation.asOf, listAsOf = contract.todayListAsOf, listEnds = listEnds(HLClock.now()),
    ).filter { dose ->
        !dose.isReopened && !isBeingTakenBack(dose) && todayIntakes.none { row ->
            MedicationSettledDose.of(row)?.let { !it.isExtra && (row.id == dose.intakeId || dose.isSameSlot(it.medicationId, it.slotAt)) } == true
        }
    }

/** The end of today, when the list on hand is of today. One of another day supersedes as before. */
internal fun MedicationsStore.listEnds(now: Instant): Instant? {
    if (contract.todayListDay != MedicationDayKey.string(now, profileTimeZone)) return null
    val calendar = Calendar(profileTimeZone)
    return calendar.dateByAddingDays(1, to = calendar.startOfDay(now))
}

/** Every dose known to be taken or skipped: the rows of the list, and what only the ledger holds. */
fun MedicationsStore.settledDoses(): List<MedicationSettledDose> =
    todayIntakes.mapNotNull { MedicationSettledDose.of(it) } +
        (ledgerOnlyResolvedDoses + ledgerOnlyExtraTakes).map(MedicationSettledDose::of)

/** The takes without a slot no row of today shows: of another day, or still waiting to be sent. */
private val MedicationsStore.ledgerOnlyExtraTakes: List<ResolvedDose>
    get() = resolvedDoseLedger.extraTakes(recordedAfter = doseConfirmation.asOf, listAsOf = contract.todayListAsOf).filter { take ->
        !isBeingTakenBack(take) && todayIntakes.none { row ->
            row.status == IntakeStatus.taken && (row.id == take.intakeId || row.takenAt?.let { take.isSameSlot(row.medicationId, it) } == true)
        }
    }

/** The whole list with the next dose of each medication settled. */
val MedicationsStore.dueMedications: List<Medication>
    get() = settlingNextDose(medications)

/** The rows of today without those a plan counted from the last dose left behind. One taken back on this device is open again. */
internal val MedicationsStore.listedIntakes: List<MedicationIntake>
    get() {
        // A dose that waits to be sent moves the date of the plan, though the server has not said so yet.
        val counted = medications.filter { medication -> medication.schedule.entries.any { it.cadence is Cadence.Rolling } }
        if (counted.isEmpty()) return todayIntakes
        val doses = settledDoses()
        val named = counted.filter(MedicationNextDose::countsFromTheLastDose)
            .map { MedicationNextDose.settling(it, doses, timeZone = profileTimeZone, now = HLClock.now()) }
        val left = todayIntakes.filter { row ->
            !row.isSettled && !row.isSynthesizedPlaceholder && (
                named.any { it.id == row.medicationId && MedicationNextDose.isLeftBehind(row.slot, it) } ||
                    // A server before 1.51 files the dose beside the open row, also with another plan beside it.
                    counted.any { it.id == row.medicationId } && doses.any { it.isExtra && it.medicationId == row.medicationId && MedicationNextDose.isOnTheMinute(it, row.slot) }
                )
        }
        if (left.isEmpty()) return todayIntakes
        val reopened = resolvedDoseLedger.reopenings()
        val gone = left.filter { row ->
            reopened.none { row.isOn(it) } && contract.reopenedSlots.none { row.isDose(of = it.medicationId, at = it.slotAt) }
        }
        return todayIntakes - gone.toSet()
    }

fun MedicationsStore.settlingNextDose(
    medications: List<Medication>,
    /** Read from a file, so a page keeps them until the list changes. */
    doses: List<MedicationSettledDose> = settledDoses(),
    now: Instant = HLClock.now(),
): List<Medication> {
    // A placeholder of the app is the plan's word, not the server's.
    val open = listedIntakes.filter { (it.status == IntakeStatus.pending || it.status == IntakeStatus.snoozed) && !it.isSynthesizedPlaceholder }
    return medications.map { medication ->
        val slots = open.filter { it.medicationId == medication.id }.map { it.slot } + reopenedSlots(medication, now, doses)
        MedicationNextDose.settling(medication, doses, openSlots = slots, timeZone = profileTimeZone, now = now)
    }
}

// MARK: - Taken back while the list still counts it

/** A slot whose take was taken back on this device. */
internal data class ReopenedSlot(
    val medicationId: String,
    val slotAt: Instant,
    /** The server had bound the take to this slot. Otherwise the plan has to have it: an extra dose leaves no slot open. */
    val isBound: Boolean,
    /** `nextDueAt` of the list at that moment. Another one is a newer answer, and the server's word counts again. */
    val listedDue: Instant?,
)

/**
 * A take that is deleted leaves today's list, and with it went the only sign
 * that its slot is open. The list had moved on to tomorrow, and the card said so
 * for as long as the delete waited in the queue.
 */
internal fun MedicationsStore.noteReopenedSlot(medicationId: String, slotAt: Instant) {
    val row = todayIntakes.firstOrNull { it.isDose(of = medicationId, at = slotAt) }
    val note = ReopenedSlot(
        medicationId, slotAt, isBound = row?.doseState?.slotInstant != null, listedDue = medications.firstOrNull { it.id == medicationId }?.nextDueAt,
    )
    contract.reopenedSlots = contract.reopenedSlots.filterNot { it.medicationId == medicationId && it.slotAt == slotAt } + note
}

/** The list was read: what it answers anew is no longer noted. */
internal fun MedicationsStore.dropAnsweredReopenings() {
    contract.reopenedSlots = contract.reopenedSlots.filter { note -> medications.any { it.id == note.medicationId && it.nextDueAt == note.listedDue } }
}

/** The noted slots of today or later that stand in the plan and that nobody took since. */
internal fun MedicationsStore.reopenedSlots(
    medication: Medication,
    now: Instant = HLClock.now(),
    doses: List<MedicationSettledDose>? = null,
): List<Instant> {
    val listed = medications.firstOrNull { it.id == medication.id }?.nextDueAt
    val notes = contract.reopenedSlots.filter { it.medicationId == medication.id && it.listedDue == listed }
    if (notes.isEmpty()) return emptyList()
    val known = doses ?: settledDoses()
    val today = Calendar(profileTimeZone).startOfDay(now)
    return notes.filter { note ->
        note.slotAt >= today && (note.isBound || MedicationNextDose.isPlanned(note.slotAt, medication, profileTimeZone, now)) &&
            !MedicationNextDose.isSettled(note.slotAt, medication, known, profileTimeZone, now)
    }.map { it.slotAt }
}

// omitted: dosesOfDayBefore: the list of the day before stands in todayIntakes until the new one is there
// omitted: beyondToday: LocalReminderFeed holds the doses of other days
