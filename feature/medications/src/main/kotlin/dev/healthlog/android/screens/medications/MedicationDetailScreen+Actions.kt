package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationDoseHistoryRow
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.repositories.SeenIntake
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.applyOptimisticDelete
import dev.healthlog.android.stores.applyOptimisticMark
import dev.healthlog.android.stores.applyOptimisticTimeEdit
import dev.healthlog.android.stores.completedForUndo
import dev.healthlog.android.stores.deleteIntake
import dev.healthlog.android.stores.editIntakeTakenAt
import dev.healthlog.android.stores.markIntakeRetroactively
import dev.healthlog.android.stores.offerUndoForDeletedIntake
import dev.healthlog.android.stores.pinIntakeToSlot
import dev.healthlog.android.stores.rollbackOptimisticDelete
import dev.healthlog.android.stores.rollbackOptimisticMark
import dev.healthlog.android.stores.unpinIntake
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import java.time.Instant
import kotlinx.coroutines.delay

// inlined: reconcileLowSupplyAlert: the reminders do it with every change of the list

// MARK: - Retro-mutate wiring

/**
 * The entry changes at once, then the server is asked. Taken or waiting to be
 * sent it stays, refused it goes back to what it was.
 */
internal fun MedicationDetailScreenState.retroMark(event: PaginatedIntakeEvent, status: IntakeStatus) {
    dismissRefusal()
    val original = store.applyOptimisticMark(event.id, status) ?: return
    val medicationId = store.medication.id
    Task {
        val outcome = medicationsStore.markIntakeRetroactively(
            medicationId, event.id, status, scheduledAt = event.scheduledFor, shown = SeenIntake.shown(event),
        )
        handleOutcome(outcome) { store.rollbackOptimisticMark(event.id, original) }
    }
}

/** When a logged dose was taken. Only the time is sent. */
internal fun MedicationDetailScreenState.editIntakeTime(event: PaginatedIntakeEvent, to: Instant) {
    dismissRefusal()
    val original = store.applyOptimisticTimeEdit(event.id, takenAt = to) ?: return
    val medicationId = store.medication.id
    Task {
        val outcome = medicationsStore.editIntakeTakenAt(medicationId, event.id, takenAt = to, shown = SeenIntake.shown(event))
        handleOutcome(outcome) { store.rollbackOptimisticMark(event.id, original) }
    }
}

internal fun MedicationDetailScreenState.deleteIntake(event: PaginatedIntakeEvent) {
    dismissRefusal()
    // An entry of the ledger may not be on the pages loaded; it is deleted all the same.
    val snapshot = store.applyOptimisticDelete(event.id)
    val medicationId = store.medication.id
    // What the person looked at, not what is read below.
    val shown = SeenIntake.shown(event)
    Task {
        // Read before the entry is gone, so the undo brings the injection site back as well.
        val complete = medicationsStore.completedForUndo(event, known = snapshot?.event, medicationId = medicationId)
        // With the slot, what this device marked for it goes as well.
        val outcome = medicationsStore.deleteIntake(medicationId, event.id, shown, slotAt = event.scheduledFor)
        handleOutcome(outcome) { if (snapshot != null) store.rollbackOptimisticDelete(snapshot.event, at = snapshot.index) }
        if (outcome is MedicationsStore.WriteOutcome.Success) {
            medicationsStore.offerUndoForDeletedIntake(complete, medicationId) { reloadAfterDose() }
        }
    }
}

// MARK: - Ledger-row actions

internal fun MedicationDetailScreenState.ledgerRetroMark(row: MedicationDoseHistoryRow, status: IntakeStatus) {
    dismissRefusal()
    val intake = row.intake ?: return
    val eventId = intake.id ?: return
    val medicationId = store.medication.id
    val original = store.applyOptimisticMark(eventId, status)
    Task {
        val outcome = medicationsStore.markIntakeRetroactively(
            medicationId, eventId, status, scheduledAt = intake.scheduledFor, shown = SeenIntake.shown(intake),
        )
        handleOutcome(outcome) { if (original != null) store.rollbackOptimisticMark(eventId, original) }
    }
}

/** Counts a dose taken off the plan for the free slot nearest to it. */
internal fun MedicationDetailScreenState.ledgerPin(row: MedicationDoseHistoryRow) {
    dismissRefusal()
    val intake = row.intake ?: return
    val eventId = intake.id ?: return
    val slot = row.nearestSlot?.at ?: return
    val medicationId = store.medication.id
    Task {
        handleOutcome(medicationsStore.pinIntakeToSlot(medicationId, eventId, slotInstant = slot, shown = SeenIntake.shown(intake))) {}
    }
}

/** The server then finds the slot by the time the dose was taken. */
internal fun MedicationDetailScreenState.ledgerUnpin(row: MedicationDoseHistoryRow) {
    dismissRefusal()
    val intake = row.intake ?: return
    val eventId = intake.id ?: return
    val medicationId = store.medication.id
    Task {
        handleOutcome(medicationsStore.unpinIntake(medicationId, eventId, shown = SeenIntake.shown(intake))) {}
    }
}

/** The entry behind a row of the ledger, as the delete wants it, with everything an undo has to bring back. The site stands only on the pages. */
internal fun MedicationDetailScreenState.deleteCandidate(`for`: MedicationDoseHistoryRow): PaginatedIntakeEvent? {
    val intake = `for`.intake ?: return null
    val id = intake.id ?: return null
    return PaginatedIntakeEvent(
        id = id,
        takenAt = intake.takenAt,
        skipped = intake.skipped,
        scheduledFor = intake.scheduledFor,
        injectionSite = store.intakes.firstOrNull { it.id == id }?.injectionSite,
        autoRecorded = intake.autoRecorded,
        doseTaken = intake.doseTaken,
    )
}

/**
 * Both kinds of the history. On time or late is the server's grade, and the row
 * may have another id; after a refusal the page has to show what the server has.
 */
internal suspend fun MedicationDetailScreenState.reloadHistory() {
    store.reloadDoseHistory()
    store.reloadIntakes()
}

/** A dose that was entered, corrected or deleted may be the one the head names as the next. */
internal suspend fun MedicationDetailScreenState.reloadAfterDose() {
    medicationsStore.load(force = true)
    reloadHistory()
}

internal suspend fun MedicationDetailScreenState.handleOutcome(outcome: MedicationsStore.WriteOutcome, rollback: () -> Unit) {
    when (outcome) {
        is MedicationsStore.WriteOutcome.Success -> queuedBannerShownAt = null
        is MedicationsStore.WriteOutcome.Queued -> {
            val shownAt = HLClock.now()
            queuedBannerShownAt = shownAt
            Task {
                delay(3_000)
                // A newer one keeps it up for its own three seconds.
                if (queuedBannerShownAt == shownAt) queuedBannerShownAt = null
            }
        }
        is MedicationsStore.WriteOutcome.Failed -> {
            rollback()
            queuedBannerShownAt = null
        }
    }
    when (outcome) {
        is MedicationsStore.WriteOutcome.Success -> reloadAfterDose()
        // Reading the list would take the reason off the page.
        is MedicationsStore.WriteOutcome.Failed -> reloadHistory()
        // What waits is shown as the person left it.
        is MedicationsStore.WriteOutcome.Queued -> Unit
    }
}
