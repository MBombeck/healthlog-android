package dev.healthlog.android.stores

import dev.healthlog.android.models.GlucoseContext
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.create
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException

/** True also for one that waits in the outbox: it is saved. iOS 1.7 says no, and the reading is typed a second time. */
suspend fun MeasurementsStore.capture(
    kind: MetricKind,
    value: MeasurementValue,
    note: String?,
    glucoseContext: GlucoseContext? = null,
    recordedAt: Instant = HLClock.now(),
): Boolean = captureReturningOutcome(kind, value, note, glucoseContext, recordedAt) !is WriteOutcome.Failed

suspend fun MeasurementsStore.captureReturningOutcome(
    kind: MetricKind,
    value: MeasurementValue,
    note: String?,
    glucoseContext: GlucoseContext? = null,
    recordedAt: Instant = HLClock.now(),
): WriteOutcome = commit(kind, value, note, glucoseContext, recordedAt).first

/** The row that is kept, so the receipt can take exactly that one back: of the server, or the one that waits. Null when nothing is. */
suspend fun MeasurementsStore.captureReturningSaved(
    kind: MetricKind,
    value: MeasurementValue,
    note: String?,
    glucoseContext: GlucoseContext? = null,
    recordedAt: Instant = HLClock.now(),
): Measurement? = commit(kind, value, note, glucoseContext, recordedAt).second

/** The one way in: shown at once, sent, written into the health store of the phone, and taken back when the server refuses. */
private suspend fun MeasurementsStore.commit(
    kind: MetricKind,
    value: MeasurementValue,
    note: String?,
    glucoseContext: GlucoseContext?,
    recordedAt: Instant,
): Pair<WriteOutcome, Measurement?> {
    val gone = WriteOutcome.Failed(HLError.Canceled) to null
    val lease = captureAuthenticatedSessionLease() ?: return gone
    val local = Measurement(
        id = "local-${UUID.randomUUID().toString().uppercase()}",
        kind = kind,
        recordedAt = recordedAt,
        value = value,
        note = note,
        source = MeasurementSource.manual,
        glucoseContext = glucoseContext.takeIf { kind == MetricKind.glucose },
    )
    bumpMutationGeneration()
    insertChronologically(local)
    try {
        lease.requireCurrent()
        val saved = repo.create(local)
        lease.requireCurrent()
        noteWriteSettled()
        // A load in between may have thrown the row away, or brought the one of the server.
        when {
            recent.any { it.id == local.id } -> recent = recent.map { if (it.id == local.id) saved else it }
            recent.none { it.id == saved.id } -> insertChronologically(saved)
        }
        mirror(saved)
        if (!lease.isCurrent()) return gone
        onCaptured?.invoke(saved)
        return WriteOutcome.Success to saved
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        if (!lease.isCurrent()) return gone
        val mapped = failure.asHLError()
        if (mapped.shouldPersistToOutbox) return WriteOutcome.Queued to local
        error = mapped
        recent = recent.filter { it.id != local.id }
        return WriteOutcome.Failed(mapped) to null
    }
}

/** A copy that fails takes nothing back. */
private suspend fun MeasurementsStore.mirror(saved: Measurement) {
    try {
        healthKit?.write(saved)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        HLLog.healthKit.warning("HK-Mirror write (measurement) failed: ${error.javaClass.simpleName}")
    }
}

/** The list has the newest first, and a reading may be from last week. */
private fun MeasurementsStore.insertChronologically(measurement: Measurement) {
    val index = recent.indexOfFirst { it.recordedAt <= measurement.recordedAt }.let { if (it < 0) recent.size else it }
    recent = recent.take(index) + measurement + recent.drop(index)
}
