package dev.healthlog.android.services.thresholdnudge

import dev.healthlog.android.stores.LogoutClearable
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant

/**
 * A value that stays out of its range is said once a day, not with every
 * reading. A reading back in the range forgets it, so the next one out of it is
 * said again. Holds the marker and the moment, no value.
 */
object ThresholdNudgeDebounceStore : LogoutClearable {
    internal const val mapKey = "hl.threshold.outOfRangeNudge.debounce.v1"

    /** Seconds. */
    const val cooldown = 24.0 * 60 * 60

    fun isDebounced(key: String, now: Instant = HLClock.now(), cooldown: Double = this.cooldown, defaults: UserDefaults = UserDefaults.standard): Boolean {
        val last = load(defaults)[key] ?: return false
        return now.timeIntervalSince(last) < cooldown
    }

    /** Drops what is older than [cooldown], so the list stays short. */
    fun recordNudge(key: String, now: Instant = HLClock.now(), cooldown: Double = this.cooldown, defaults: UserDefaults = UserDefaults.standard) =
        save((load(defaults) + (key to now)).filterValues { now.timeIntervalSince(it) < cooldown }, defaults)

    fun clear(key: String, defaults: UserDefaults = UserDefaults.standard) {
        val map = load(defaults)
        if (key in map) save(map - key, defaults)
    }

    /** With the account. */
    fun clearAll(defaults: UserDefaults = UserDefaults.standard) = defaults.removeObject(forKey = mapKey)

    override fun clearOnLogout() = clearAll()

    // The defaults of this app hold no dictionary: one line for each marker, the moment in front.

    private fun load(defaults: UserDefaults): Map<String, Instant> = defaults.stringArray(forKey = mapKey).orEmpty().mapNotNull { line ->
        line.substringBefore(' ').toLongOrNull()?.let { line.substringAfter(' ') to Instant.ofEpochMilli(it) }
    }.toMap()

    private fun save(map: Map<String, Instant>, defaults: UserDefaults) =
        if (map.isEmpty()) clearAll(defaults) else defaults.set(map.map { (key, at) -> "${at.toEpochMilli()} $key" }, forKey = mapKey)
}

// inlined: prune: recordNudge
