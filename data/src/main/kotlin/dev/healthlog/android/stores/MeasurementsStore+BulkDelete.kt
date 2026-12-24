package dev.healthlog.android.stores

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.PendingWithdrawal
import dev.healthlog.android.repositories.bulkDelete
import dev.healthlog.android.repositories.delete
import dev.healthlog.android.repositories.isProvisionalEntityID
import dev.healthlog.android.repositories.restore
import dev.healthlog.android.repositories.withdrawQueuedDelete
import dev.healthlog.android.stores.MeasurementDeleteOutcome.State
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Several at once, after the question on the page and without an undo. Of a blood pressure both halves go. */
suspend fun MeasurementsStore.bulkDelete(measurementsToDelete: List<Measurement>): Boolean {
    val lease = captureAuthenticatedSessionLease() ?: return false
    if (measurementsToDelete.isEmpty()) return true
    val snapshot = recent
    val ids = measurementsToDelete.flatMap { listOfNotNull(it.id, it.bloodPressureDiastolicId) }
    val pulses = if (serverTakesWholeReading) measurementsToDelete.flatMap { readingPulseRows(of = it) }.map { it.id } else emptyList()
    val removed = (ids + pulses).toSet()
    bumpMutationGeneration()
    recent = snapshot.filter { it.id !in removed }
    return try {
        lease.requireCurrent()
        repo.bulkDelete(ids)
        lease.requireCurrent()
        noteWriteSettled()
        removeOwnHealthKitCopies(of = measurementsToDelete)
        true
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!lease.isCurrent()) return false
        val mapped = failure.asHLError()
        error = mapped
        if (!mapped.shouldPersistToOutbox) recent = snapshot
        false
    }
}

// MARK: - Single delete

/** The undo is offered before the request goes out, so it is there while the answer still takes its time. */
suspend fun MeasurementsStore.delete(measurement: Measurement): Boolean {
    val lease = captureAuthenticatedSessionLease() ?: return false
    val snapshot = recent
    val plan = deletePlan(`for` = measurement)
    val outcome = MeasurementDeleteOutcome()
    bumpMutationGeneration()
    val removed = plan.localIDs
    recent = snapshot.filter { it.id !in removed }
    undoCoordinator?.enqueue(message = localized("undo.measurement.removed")) { undoDelete(plan, outcome) }
    try {
        lease.requireCurrent()
        when (val wire = plan.wire) {
            is MeasurementDeletePlan.Wire.Single -> repo.delete(id = wire.id)
            is MeasurementDeletePlan.Wire.Bulk -> repo.bulkDelete(wire.ids)
        }
        outcome.settle(State.landed)
        lease.requireCurrent()
        noteWriteSettled()
        removeOwnHealthKitCopies(of = listOf(plan.row) + plan.pulseRows)
        return true
    } catch (cancellation: CancellationException) {
        // Its row waits in the outbox, and the undo must not wait for ever.
        outcome.settle(State.queued)
        throw cancellation
    } catch (failure: Exception) {
        val mapped = failure.asHLError()
        outcome.settle(if (mapped.shouldPersistToOutbox) State.queued else State.failed)
        if (!lease.isCurrent()) return false
        error = mapped
        if (!mapped.shouldPersistToOutbox) {
            recent = snapshot
            undoCoordinator?.dismiss(reason = UndoCoordinator.DismissReason.cancelled)
        }
        return false
    }
}

// MARK: - Undo

/** The same reading comes back: its id, its time, its source. Written anew it is only when the server has nothing left to restore. */
private suspend fun MeasurementsStore.undoDelete(plan: MeasurementDeletePlan, outcome: MeasurementDeleteOutcome) {
    outcome.settled()
    if (OutboxQueue.isProvisionalEntityID(plan.row.id)) {
        // The server never knew it. Its delete took the waiting row back.
        if (outcome.state != State.failed) restoreDeletedMeasurement(plan.row)
        return
    }
    when (outcome.state) {
        State.failed, State.pending -> Unit
        State.landed -> restoreReading(plan, deleteLanded = true)
        State.queued -> {
            val withdrawal = repo.withdrawQueuedDelete(ids = plan.wireIDs)
            if (withdrawal is PendingWithdrawal.Withdrawn && !withdrawal.mayHaveLanded) {
                bumpMutationGeneration()
                (listOf(plan.row) + plan.pulseRows).forEach { reinsert(it) }
                noteWriteSettled()
            } else {
                // It may have got there. Restoring a row that is not deleted changes nothing.
                restoreReading(plan, deleteLanded = false)
            }
        }
    }
}

/** When it fails, the rows go again and the page says so. Written anew the reading could stand there twice. */
private suspend fun MeasurementsStore.restoreReading(plan: MeasurementDeletePlan, deleteLanded: Boolean) {
    val lease = captureAuthenticatedSessionLease() ?: return
    bumpMutationGeneration()
    val rows = listOf(plan.row) + plan.pulseRows
    rows.forEach { reinsert(it) }
    try {
        lease.requireCurrent()
        val restored = repo.restore(ids = plan.wireIDs)
        lease.requireCurrent()
        if (restored > 0) {
            noteWriteSettled()
            restoreOwnHealthKitCopies(of = rows)
        } else if (deleteLanded) {
            removeAgain(plan)
            restoreDeletedMeasurement(plan.row)
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!lease.isCurrent()) return
        error = failure.asHLError()
        removeAgain(plan)
    }
}

private fun MeasurementsStore.removeAgain(plan: MeasurementDeletePlan) {
    bumpMutationGeneration()
    val ids = plan.localIDs
    recent = recent.filter { it.id !in ids }
}

/** Entered once more, at its own time. */
private suspend fun MeasurementsStore.restoreDeletedMeasurement(measurement: Measurement) {
    val lease = captureAuthenticatedSessionLease() ?: return
    bumpMutationGeneration()
    reinsert(measurement)
    capture(
        kind = measurement.kind, value = measurement.value, note = measurement.note, glucoseContext = measurement.glucoseContext,
        recordedAt = measurement.recordedAt,
    )
    if (!lease.isCurrent()) return
    // The new row has another id.
    recent = recent.filter { it.id != measurement.id }
}

// MARK: - Copies in the health store of the phone

/** One after the other: a rewrite must never overtake a later delete of the same reading. */
private val copyEdits = Mutex()

private fun enqueueCopyEdit(edit: suspend () -> Unit) {
    Task { copyEdits.withLock { tryOrNull { edit() } } }
}

internal fun MeasurementsStore.replaceOwnHealthKitCopy(of: Measurement, with: Measurement) {
    val healthKit = healthKit
    // One that was never sent has no copy yet. Its create writes one.
    if (healthKit == null || OutboxQueue.isProvisionalEntityID(of.id)) return
    enqueueCopyEdit { healthKit.replaceOwnCopy(of = of, with = with) }
}

internal fun MeasurementsStore.removeOwnHealthKitCopies(of: List<Measurement>) {
    val healthKit = healthKit ?: return
    val sent = of.filter { !OutboxQueue.isProvisionalEntityID(it.id) }
    if (sent.isNotEmpty()) enqueueCopyEdit { sent.forEach { healthKit.removeOwnCopies(of = it) } }
}

/** Each by the way it once came: entered here, or from the server. */
internal fun MeasurementsStore.restoreOwnHealthKitCopies(of: List<Measurement>) {
    val healthKit = healthKit ?: return
    val (entered, mirrored) = of.partition { it.source == MeasurementSource.manual }
    enqueueCopyEdit {
        entered.forEach { tryOrNull { healthKit.write(it) } }
        if (mirrored.isNotEmpty()) healthKit.mirrorServerMeasurements(mirrored)
    }
}
