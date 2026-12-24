package dev.healthlog.android.util

import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys

/**
 * Whether the server takes the picked day itself, as `YYYY-MM-DD`, where only
 * the day counts. It then judges "not in the future" by the calendar of the
 * profile. An older one compares moments and gets one, as before.
 */
object DateOnlyInput {
    fun isOpen(defaults: UserDefaults = UserDefaults.standard): Boolean =
        ServerFeatureKeys.isOpen(ServerFeatureKey.recordsDateOnlyInput, defaults = defaults)
}
