package dev.healthlog.android.services

import dev.healthlog.android.models.HealthKitBackfillWindow
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** The chosen start of the first import, per account. A setting and no health data, so it survives a sign-out. */
object HealthKitBackfillWindowStorage {
    const val defaultsKeyPrefix = "hl.healthkit.backfillWindow."

    fun persist(window: HealthKitBackfillWindow, userId: String?, defaults: UserDefaults = UserDefaults.standard) =
        defaults.set(window.rawValue, forKey = key(userId))

    /** Null before anybody chose. */
    fun load(userId: String?, defaults: UserDefaults = UserDefaults.standard): HealthKitBackfillWindow? =
        HealthKitBackfillWindow.entries.fromRawValue(defaults.string(forKey = key(userId)))

    fun clear(userId: String?, defaults: UserDefaults = UserDefaults.standard) = defaults.removeObject(forKey = key(userId))

    fun key(`for`: String?): String = defaultsKeyPrefix + partitionToken(`for`)

    /** The id of the account as part of a key: only letters, digits, `_` and `-`, at most 64. */
    fun partitionToken(`for`: String?): String {
        val raw = `for`?.trimmingWhitespacesAndNewlines().orEmpty()
        val sanitized = raw.filter { it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' || it == '_' || it == '-' }
        return sanitized.take(64).ifEmpty { "_anonymous" }
    }
}

// inlined: HealthKitBackfillWindowStore: HealthKitBackfillWindowStorage, because it holds nothing itself and a store takes part in the sign-out
