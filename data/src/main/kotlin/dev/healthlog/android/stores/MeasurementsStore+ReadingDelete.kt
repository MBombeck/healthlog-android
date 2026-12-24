package dev.healthlog.android.stores

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.isSyntheticServerRow
import dev.healthlog.android.util.KnownServerVersion
import kotlinx.coroutines.CompletableDeferred

// A blood pressure is up to three rows of the server: systolic, diastolic and
// the pulse of the cuff, of one source and one moment. From 1.46.2 on it deletes
// and restores all of them from one id. An older one is sent both halves and
// keeps the pulse, so the pulse stays here too.

object BloodPressureReadingDelete {
    const val minimumServerVersion = "1.46.2"
}

/** What one delete asks of the server and takes off the list. Decided once, so its undo knows what was asked. */
data class MeasurementDeletePlan(
    val row: Measurement,
    /** Only those the server deletes as well. */
    val pulseRows: List<Measurement>,
    val wire: Wire,
    val serverTakesWholeReading: Boolean,
) {
    sealed interface Wire {
        data class Single(val id: String) : Wire
        data class Bulk(val ids: List<String>) : Wire
    }

    val localIDs: Set<String>
        get() = (listOf(row.id) + pulseRows.map { it.id }).toSet()

    /** A restore names the same. */
    val wireIDs: List<String>
        get() = when (wire) {
            is Wire.Single -> listOf(wire.id)
            is Wire.Bulk -> wire.ids
        }
}

/** How a delete ended. Its undo waits for it: what it has to do depends on the answer. */
class MeasurementDeleteOutcome {
    enum class State {
        pending,

        /** The server deleted it. */
        landed,

        /** Waits in the outbox. */
        queued,

        /** The row is back in the list already. */
        failed,
    }

    private val answer = CompletableDeferred<State>()

    var state = State.pending
        private set
    val landed: Boolean
        get() = state == State.landed

    /** Only the first answer counts. */
    fun settle(next: State) {
        if (state != State.pending) return
        state = next
        answer.complete(next)
    }

    suspend fun settled() {
        answer.await()
    }
}

/** By the rule of the server. Never a sum of several readings. */
internal fun MeasurementsStore.readingPulseRows(of: Measurement): List<Measurement> {
    if (of.kind != MetricKind.bloodPressure) return emptyList()
    return recent.filter {
        it.kind == MetricKind.pulse && it.id != of.id && it.source == of.source && it.recordedAt == of.recordedAt && !it.isSyntheticServerRow &&
            it.externalUUID?.startsWith("stats:") != true
    }
}

internal val MeasurementsStore.serverTakesWholeReading: Boolean
    get() = KnownServerVersion.isAtLeast(BloodPressureReadingDelete.minimumServerVersion, defaults = serverVersionDefaults)

internal fun MeasurementsStore.deletePlan(`for`: Measurement): MeasurementDeletePlan {
    val single = MeasurementDeletePlan.Wire.Single(`for`.id)
    val takesAll = `for`.kind == MetricKind.bloodPressure && serverTakesWholeReading
    val diastolicID = `for`.bloodPressureDiastolicId.takeIf { `for`.kind == MetricKind.bloodPressure && !takesAll }
    return MeasurementDeletePlan(
        row = `for`,
        pulseRows = if (takesAll) readingPulseRows(of = `for`) else emptyList(),
        wire = if (diastolicID != null) MeasurementDeletePlan.Wire.Bulk(listOf(`for`.id, diastolicID)) else single,
        serverTakesWholeReading = takesAll,
    )
}

/** Where its time puts it, in the place of an old copy. */
internal fun MeasurementsStore.reinsert(measurement: Measurement) {
    val others = recent.filter { it.id != measurement.id }
    val index = others.indexOfFirst { it.recordedAt < measurement.recordedAt }.let { if (it < 0) others.size else it }
    recent = others.take(index) + measurement + others.drop(index)
}

// omitted: waiters: a deferred answer keeps those who wait for it
