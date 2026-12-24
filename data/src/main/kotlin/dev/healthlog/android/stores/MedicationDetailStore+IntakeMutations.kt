package dev.healthlog.android.stores

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.util.HLClock
import java.time.Instant

/** Shows the mark before the server has it. Answers the row as it was. */
fun MedicationDetailStore.applyOptimisticMark(eventId: String, status: IntakeStatus, now: Instant = HLClock.now()): PaginatedIntakeEvent? =
    replace(eventId) { original ->
        when (status) {
            IntakeStatus.taken -> original.copy(takenAt = minOf(original.scheduledFor, now), skipped = false, autoRecorded = null)
            IntakeStatus.skipped -> original.copy(takenAt = null, skipped = true, autoRecorded = null)
            IntakeStatus.pending, IntakeStatus.snoozed, IntakeStatus.missed, IntakeStatus.unknown -> original
        }
    }

fun MedicationDetailStore.applyOptimisticTimeEdit(eventId: String, takenAt: Instant): PaginatedIntakeEvent? =
    replace(eventId) { it.copy(takenAt = takenAt, autoRecorded = null) }

private fun MedicationDetailStore.replace(eventId: String, patch: (PaginatedIntakeEvent) -> PaginatedIntakeEvent): PaginatedIntakeEvent? {
    val original = intakes.firstOrNull { it.id == eventId } ?: return null
    intakesGeneration += 1
    intakes = intakes.map { if (it.id == eventId) patch(it) else it }
    return original
}

/** Refused. A row that is gone meanwhile comes back on top until the next load. */
fun MedicationDetailStore.rollbackOptimisticMark(eventId: String, original: PaginatedIntakeEvent) {
    intakes = if (intakes.any { it.id == eventId }) intakes.map { if (it.id == eventId) original else it } else listOf(original) + intakes
}

/** A tuple in Swift. */
data class DeletedIntake(val event: PaginatedIntakeEvent, val index: Int)

fun MedicationDetailStore.applyOptimisticDelete(eventId: String): DeletedIntake? {
    val index = intakes.indexOfFirst { it.id == eventId }
    if (index < 0) return null
    val event = intakes[index]
    intakesGeneration += 1
    intakes = intakes.filterIndexed { position, _ -> position != index }
    return DeletedIntake(event, index)
}

fun MedicationDetailStore.rollbackOptimisticDelete(event: PaginatedIntakeEvent, at: Int) {
    intakes = intakes.toMutableList().also { it.add(at.coerceIn(0, it.size), event) }
}
