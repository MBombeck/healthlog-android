package dev.healthlog.android.stores

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.repositories.SeenIntake
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized
import dev.healthlog.android.widgetshared.ExternalTakeLog
import java.time.Instant

/**
 * "Just logged as taken": a dose from a notification can be undone the next
 * time the app opens. Only once its row is in the list, else there is nothing
 * to delete.
 */
fun MedicationsStore.offerUndoForExternalTake(now: Instant = HLClock.now()) {
    val undoCoordinator = undoCoordinator ?: return
    val intakes = todayIntakes
    val entry = externalTakeLog.takeOffer(now, isUndoable = { MedicationsStore.intakeToUndo(`for` = it, `in` = intakes) != null }) ?: return
    val intake = MedicationsStore.intakeToUndo(`for` = entry, `in` = intakes) ?: return
    val sessionLease = captureAuthenticatedSessionLease() ?: return
    undoCoordinator.enqueue(message = localized("undo.medication.taken.elsewhere"), ttl = 8.0) {
        if (!sessionLease.isCurrent()) return@enqueue
        // The slot and the key go along: the dose is noted on this phone under both.
        val writeKey = entry.idempotencyKey ?: intake.idempotencyKey
        deleteIntake(
            medicationId = intake.medicationId,
            eventId = intake.id,
            // Only while the row still says what the list shows: somebody may have corrected it since.
            shown = SeenIntake.shown(intake),
            expected = undoPrecondition(syncVersion = intake.syncVersion, idempotencyKey = writeKey),
            slotAt = intake.doseState?.slotInstant ?: intake.scheduledAt,
            writeKey = writeKey,
        )
    }
}

/** The row this device wrote and no other one: by its id, else by the key of the write. */
internal fun MedicationsStore.Companion.intakeToUndo(`for`: ExternalTakeLog.Entry, `in`: List<MedicationIntake>): MedicationIntake? {
    val binding = `for`.binding
    if (binding.isEmpty) return null
    return `in`.firstOrNull { intake ->
        intake.medicationId == `for`.medicationId && intake.status == IntakeStatus.taken && !intake.isSynthesizedPlaceholder &&
            if (binding.rowID != null) intake.id == binding.rowID else binding.idempotencyKey != null && intake.idempotencyKey == binding.idempotencyKey
    }
}

/** A deleted entry can be brought back: it is recorded again at its time. [afterRestore] reads the page again. */
fun MedicationsStore.offerUndoForDeletedIntake(event: PaginatedIntakeEvent, medicationId: String, afterRestore: suspend () -> Unit) {
    val undoCoordinator = undoCoordinator ?: return
    val restore = MedicationsStore.restoration(of = event) ?: return
    val sessionLease = captureAuthenticatedSessionLease() ?: return
    undoCoordinator.enqueue(message = localized("undo.medication.intake.deleted")) {
        if (!sessionLease.isCurrent()) return@enqueue
        logIntakeFree(
            medicationId = medicationId,
            takenAt = restore.takenAt,
            skipped = restore.skipped,
            scheduledFor = event.scheduledFor,
            doseTaken = event.doseTaken,
            injectionSite = event.injectionSite?.let { InjectionSite.fromServerRawValue(it) },
        )
        afterRestore()
    }
}

/** A tuple in Swift. */
data class IntakeRestoration(val takenAt: Instant, val skipped: Boolean)

/** Null for an open row: there is nothing to bring back. */
fun MedicationsStore.Companion.restoration(of: PaginatedIntakeEvent): IntakeRestoration? = when {
    of.skipped -> IntakeRestoration(of.scheduledFor, skipped = true)
    else -> of.takenAt?.let { IntakeRestoration(it, skipped = false) }
}
