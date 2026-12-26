package dev.healthlog.android.services.thresholdnudge

import dev.healthlog.android.util.UserDefaults

/** Whether this phone says that a reading is out of its range. Off until somebody turns it on. */
object ThresholdNudgePrefStore {
    internal const val enabledKey = "hl.threshold.outOfRangeNudge.enabled.v1"

    fun isEnabled(defaults: UserDefaults = UserDefaults.standard): Boolean = defaults.bool(forKey = enabledKey)

    fun setEnabled(enabled: Boolean, defaults: UserDefaults = UserDefaults.standard) = defaults.set(enabled, forKey = enabledKey)
}
