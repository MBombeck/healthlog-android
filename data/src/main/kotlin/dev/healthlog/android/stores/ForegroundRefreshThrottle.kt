package dev.healthlog.android.stores

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant

/** Lets a pass run once in [window] seconds. */
class ForegroundRefreshThrottle(private val window: Double) {
    var lastRunAt: Instant? = null
        private set

    /** True, and noted, when the last run is long enough ago. */
    fun shouldRun(force: Boolean = false, now: Instant = HLClock.now()): Boolean {
        val last = lastRunAt
        if (!force && last != null && now.timeIntervalSince(last) < window) return false
        lastRunAt = now
        return true
    }

    /** Puts an earlier stamp back when the pass came to nothing. */
    fun restore(stamp: Instant?) {
        lastRunAt = stamp
    }
}
