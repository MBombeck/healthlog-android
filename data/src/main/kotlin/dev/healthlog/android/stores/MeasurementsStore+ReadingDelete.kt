package dev.healthlog.android.stores

import kotlinx.coroutines.CompletableDeferred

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
// omitted: waiters: a deferred answer keeps those who wait for it
// omitted: wireIDs, deleteReading, deleteReadings, restoreDeletedReadings: the list of readings, with its area
// omitted: BloodPressureReadingDelete, MeasurementDeletePlan, Wire, bulk, deletePlan, localIDs, minimumServerVersion, pulseRows, readingPulseRows, reinsert, row, serverTakesWholeReading, single, wire: deleting a reading, with the measurement pages
