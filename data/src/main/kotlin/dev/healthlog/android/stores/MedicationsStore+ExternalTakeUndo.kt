package dev.healthlog.android.stores

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.util.localized
import java.time.Instant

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

// omitted: offerUndoForExternalTake, intakeToUndo: doses taken from a notification or a widget, with those packages
