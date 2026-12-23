package dev.healthlog.android.services

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.sync.Semaphore

/** At most two bulk uploads at once; the server refuses more per credential. Swift declares it in `APIClient.swift`. */
class BulkUploadGate(limit: Int = 2) {
    // First come, first served, and a cancelled waiter leaves the line.
    private val places = Semaphore(maxOf(1, limit))
    private val waiting = AtomicInteger()

    suspend fun acquire() {
        if (places.tryAcquire()) return
        waiting.incrementAndGet()
        try {
            places.acquire()
        } finally {
            waiting.decrementAndGet()
        }
    }

    fun release() = places.release()

    /** For tests. */
    val waitingCount: Int
        get() = waiting.get()

    companion object {
        val paths: Set<String> = setOf(
            "/api/measurements/batch",
            "/api/insights/ecg",
            "/api/workouts/batch",
            "/api/symptoms/events/batch",
            "/api/nutrients/batch",
            "/api/mood-entries/bulk",
            "/api/cycle/day-logs/bulk",
            "/api/medications/intake/bulk",
            "/api/labs/fhir-batch",
        )

        fun covers(method: HTTPMethod, path: String): Boolean = method == HTTPMethod.post && path in paths
    }
}

// omitted: free, nextID, waiters: a Semaphore keeps them
