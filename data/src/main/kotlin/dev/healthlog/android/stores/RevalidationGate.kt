package dev.healthlog.android.stores

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant

/** Whether a list that comes back on the screen is asked for again. */
class RevalidationGate(
    /** Seconds. */
    val ttl: Double,
) {
    var lastLoadedAt: Instant? = null
        private set

    fun markLoaded(now: Instant = HLClock.now()) {
        lastLoadedAt = now
    }

    fun isStale(now: Instant = HLClock.now()): Boolean = lastLoadedAt?.let { now.timeIntervalSince(it) >= ttl } ?: true

    /** A gate of the next account knows of no load. */
    fun forget() {
        lastLoadedAt = null
    }
}
