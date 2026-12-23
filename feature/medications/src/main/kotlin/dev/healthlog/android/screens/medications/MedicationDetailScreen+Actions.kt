package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationDoseHistoryRow
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.applyOptimisticDelete
import dev.healthlog.android.stores.applyOptimisticMark
import dev.healthlog.android.stores.applyOptimisticTimeEdit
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

// omitted: reconcileLowSupplyAlert: the alert on this device comes with the reminders

// MARK: - Retro-mutate wiring

/**
 * The entry changes at once, then the server is asked. Taken or waiting to be
 * sent it stays, refused it goes back to what it was.
 */
internal fun MedicationDetailScreenState.retroMark(event: PaginatedIntakeEvent, status: IntakeStatus) {
    val original = store.applyOptimisticMark(event.id, status) ?: return
    val medicationId = store.medication.id
    Task {
        val outcome = medicationsStore.markIntakeRetroactively(medicationId, event.id, status, scheduledAt = event.scheduledFor)
        handleOutcome(outcome) { store.rollbackOptimisticMark(event.id, original) }
        if (outcome is MedicationsStore.WriteOutcome.Success) store.reloadDoseHistory()
    }
}

/** When a logged dose was taken. Only the time is sent. */
internal fun MedicationDetailScreenState.editIntakeTime(event: PaginatedIntakeEvent, to: Instant) {
    val original = store.applyOptimisticTimeEdit(event.id, takenAt = to) ?: return
    val medicationId = store.medication.id
    Task {
        val outcome = medicationsStore.editIntakeTakenAt(medicationId, event.id, takenAt = to)
        handleOutcome(outcome) { store.rollbackOptimisticMark(event.id, original) }
        // On time or late is graded from the time.
        if (outcome is MedicationsStore.WriteOutcome.Success) store.reloadDoseHistory()
    }
}

internal fun MedicationDetailScreenState.deleteIntake(event: PaginatedIntakeEvent) {
    // An entry of the ledger may not be on the pages loaded; it is deleted all the same.
    val snapshot = store.applyOptimisticDelete(event.id)
    val medicationId = store.medication.id
    Task {
        // With the slot, what this device marked for it goes as well.
        val outcome = medicationsStore.deleteIntake(medicationId, event.id, slotAt = event.scheduledFor)
        handleOutcome(outcome) { if (snapshot != null) store.rollbackOptimisticDelete(snapshot.event, at = snapshot.index) }
        if (outcome is MedicationsStore.WriteOutcome.Success) {
            store.reloadDoseHistory()
            medicationsStore.offerUndoForDeletedIntake(event, medicationId) { store.reloadDoseHistory() }
        }
    }
}

// MARK: - Ledger-row actions

/** The grade afterwards is the server's, so the ledger is read again. */
internal fun MedicationDetailScreenState.ledgerRetroMark(row: MedicationDoseHistoryRow, status: IntakeStatus) {
    val eventId = row.intake?.id ?: return
    val medicationId = store.medication.id
    val scheduledAt = row.intake?.scheduledFor ?: row.at
    val original = store.applyOptimisticMark(eventId, status)
    Task {
        val outcome = medicationsStore.markIntakeRetroactively(medicationId, eventId, status, scheduledAt = scheduledAt)
        handleOutcome(outcome) { if (original != null) store.rollbackOptimisticMark(eventId, original) }
        if (outcome is MedicationsStore.WriteOutcome.Success) store.reloadDoseHistory()
    }
}

/** Counts a dose taken off the plan for the free slot nearest to it. */
internal fun MedicationDetailScreenState.ledgerPin(row: MedicationDoseHistoryRow) {
    val eventId = row.intake?.id ?: return
    val slot = row.nearestSlot?.at ?: return
    val medicationId = store.medication.id
    Task {
        val outcome = medicationsStore.pinIntakeToSlot(medicationId, eventId, slotInstant = slot)
        handleOutcome(outcome) {}
        if (outcome is MedicationsStore.WriteOutcome.Success) store.reloadDoseHistory()
    }
}

/** The server then finds the slot by the time the dose was taken. */
internal fun MedicationDetailScreenState.ledgerUnpin(row: MedicationDoseHistoryRow) {
    val eventId = row.intake?.id ?: return
    val medicationId = store.medication.id
    Task {
        val outcome = medicationsStore.unpinIntake(medicationId, eventId)
        handleOutcome(outcome) {}
        if (outcome is MedicationsStore.WriteOutcome.Success) store.reloadDoseHistory()
    }
}

/** The entry behind a row of the ledger, as the delete wants it. */
internal fun MedicationDetailScreenState.deleteCandidate(`for`: MedicationDoseHistoryRow): PaginatedIntakeEvent? {
    val intake = `for`.intake ?: return null
    val id = intake.id ?: return null
    return PaginatedIntakeEvent(id = id, takenAt = intake.takenAt, skipped = intake.skipped, scheduledFor = intake.scheduledFor)
}

internal fun MedicationDetailScreenState.handleOutcome(outcome: MedicationsStore.WriteOutcome, rollback: () -> Unit) {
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
}
