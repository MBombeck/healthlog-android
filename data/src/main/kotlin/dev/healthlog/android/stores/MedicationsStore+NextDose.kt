package dev.healthlog.android.stores

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationNextDose
import dev.healthlog.android.models.MedicationSettledDose
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.widgetshared.ResolvedDose
import java.time.Instant

// What every surface reads about the next dose, see [MedicationNextDose]. The
// list keeps the server's `nextDueAt` as it was read, and a take in the outbox
// does not change it. So a card, a page and a widget read their medications
// here and never from the list itself. The reminders hold the slots that are
// settled themselves, see `LocalReminderFeed`.

/** Settled entries of the ledger no settled row of today carries. What the last answer supersedes is left out; what still waits counts. */
internal val MedicationsStore.ledgerOnlyResolvedDoses: List<ResolvedDose>
    get() = resolvedDoseLedger.entries(recordedAfter = doseConfirmation.asOf, listAsOf = contract.todayListAsOf).filter { dose ->
        !dose.isReopened && todayIntakes.none { row ->
            MedicationSettledDose.of(row)?.let { !it.isExtra && (row.id == dose.intakeId || dose.isSameSlot(it.medicationId, it.slotAt)) } == true
        }
    }

/** Every dose known to be taken or skipped: the rows of the list, and what only the ledger holds. */
fun MedicationsStore.settledDoses(): List<MedicationSettledDose> =
    todayIntakes.mapNotNull { MedicationSettledDose.of(it) } +
        ledgerOnlyResolvedDoses.map { MedicationSettledDose(it.medicationId, slotAt = it.slotAt, takenAt = it.takenAt, wasTaken = it.wasTaken) }

/** The whole list with the next dose of each medication settled. */
val MedicationsStore.dueMedications: List<Medication>
    get() = settlingNextDose(medications)

fun MedicationsStore.settlingNextDose(
    medications: List<Medication>,
    /** Read from a file, so a page keeps them until the list changes. */
    doses: List<MedicationSettledDose> = settledDoses(),
    now: Instant = HLClock.now(),
): List<Medication> {
    // A placeholder of the app is the plan's word, not the server's.
    val open = todayIntakes.filter { (it.status == IntakeStatus.pending || it.status == IntakeStatus.snoozed) && !it.isSynthesizedPlaceholder }
    return medications.map { medication ->
        MedicationNextDose.settling(
            medication, doses, openSlots = open.filter { it.medicationId == medication.id }.map { it.slot }, timeZone = profileTimeZone, now = now,
        )
    }
}

// omitted: dosesOfDayBefore: the list of the day before stands in todayIntakes until the new one is there
// omitted: beyondToday: LocalReminderFeed holds the doses of other days
