package dev.healthlog.android.stores

import dev.healthlog.android.util.UserDefaults

/** The hour of the evening reminder, as the account last had it. From `NotificationService+MoodReminder.swift`. */
object MoodReminderPrefStore : LogoutClearable {
    private const val hourKey = "hl.mood.reminderHour"

    /** What the server takes for somebody who never chose. */
    const val defaultHour = 22

    fun hour(defaults: UserDefaults = UserDefaults.standard): Int =
        if (defaults.contains(hourKey)) defaults.integer(forKey = hourKey).coerceIn(0, 23) else defaultHour

    fun setHour(hour: Int, defaults: UserDefaults = UserDefaults.standard) = defaults.set(hour.coerceIn(0, 23), forKey = hourKey)

    override fun clearOnLogout() = UserDefaults.standard.removeObject(forKey = hourKey)
}
