package dev.healthlog.android.stores

import dev.healthlog.android.models.medicationLowStockRunwayMax
import dev.healthlog.android.models.medicationLowStockRunwayMin
import dev.healthlog.android.util.UserDefaults

/** From how many days of supply on the account wants to be warned, as the server last said. From `NotificationService+MoodReminder.swift`. */
object LowStockRunwayPrefStore : LogoutClearable {
    private const val daysKey = "hl.medication.lowStockRunwayDays"
    private const val leadKey = "hl.medication.reorderLeadDays"

    /** "Off", which is something else than "never heard". Both read as null. */
    private const val offSentinel = -1

    fun days(defaults: UserDefaults = UserDefaults.standard): Int? {
        if (!defaults.contains(daysKey)) return null
        return defaults.integer(forKey = daysKey).takeIf { it >= medicationLowStockRunwayMin }?.coerceAtMost(medicationLowStockRunwayMax)
    }

    fun setDays(days: Int?, defaults: UserDefaults = UserDefaults.standard) =
        defaults.set(days?.coerceIn(medicationLowStockRunwayMin, medicationLowStockRunwayMax) ?: offSentinel, forKey = daysKey)

    /** How many days ahead somebody orders. Null: the server never said, and its own ten count. */
    fun leadDays(defaults: UserDefaults = UserDefaults.standard): Int? =
        if (defaults.contains(leadKey)) defaults.integer(forKey = leadKey).coerceIn(0, 60) else null

    /** An older server says nothing, then the last value stays. */
    fun setLeadDays(days: Int?, defaults: UserDefaults = UserDefaults.standard) {
        if (days != null) defaults.set(days.coerceIn(0, 60), forKey = leadKey)
    }

    override fun clearOnLogout() {
        UserDefaults.standard.removeObject(forKey = daysKey)
        UserDefaults.standard.removeObject(forKey = leadKey)
    }
}
