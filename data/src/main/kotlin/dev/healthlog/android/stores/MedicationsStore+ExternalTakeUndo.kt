package dev.healthlog.android.stores

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.repositories.SeenIntake
import dev.healthlog.android.repositories.currentRow
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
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
        // Only what this device wrote, by its own key. The row of the list gives nothing but the place on the page.
        undoOwnMark(entry.ownMark ?: return@enqueue, intake.copy(takenAt = null, takenVia = null, status = IntakeStatus.pending), sessionLease)
    }
}

/**
 * The row this device wrote and no other one, while it still says what was sent.
 * A list that names no key shows it by the row it was written to, and the server
 * then checks the key.
 */
internal fun MedicationsStore.Companion.intakeToUndo(`for`: ExternalTakeLog.Entry, `in`: List<MedicationIntake>): MedicationIntake? {
    val mark = `for`.ownMark ?: return null
    return `in`.firstOrNull { intake ->
        intake.medicationId == mark.medicationId && intake.status == IntakeStatus.taken && !intake.isSynthesizedPlaceholder &&
            SeenIntake.isSameMoment(mark.takenAt, intake.takenAt) &&
            if (intake.idempotencyKey != null) intake.idempotencyKey == mark.writeKey else mark.rowId == intake.id
    }
}

/** The dose history names no injection site. The entry with it, asked for only where the person records sites and nobody knows this one. */
suspend fun MedicationsStore.completedForUndo(event: PaginatedIntakeEvent, known: PaginatedIntakeEvent?, medicationId: String): PaginatedIntakeEvent {
    if (known?.injectionSite != null) return known
    val asks = event.takenAt != null && event.injectionSite == null && undoCoordinator != null &&
        medications.firstOrNull { it.id == medicationId }?.trackInjectionSites == true
    if (!asks) return event
    return tryOrNull { repo.currentRow(medicationId, around = event.scheduledFor) { it.id == event.id } } ?: event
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
