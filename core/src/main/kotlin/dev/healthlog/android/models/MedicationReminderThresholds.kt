package dev.healthlog.android.models

import dev.healthlog.android.util.UserDefaults
import kotlinx.serialization.Serializable

/**
 * From when on a dose is late, and from when on missed, in minutes after its
 * window. The operator of the server sets both for the web and for the
 * reminders the server sends, and the card says the same. The last known pair
 * is stored, so a cold start says it before the first answer.
 */
data class MedicationReminderThresholds(val lateMinutes: Int, val missedMinutes: Int) {
    companion object {
        /** What the web takes without a choice. */
        val standard = MedicationReminderThresholds(lateMinutes = 120, missedMinutes = 240)

        /** Wider than the form of the operator. It keeps a broken row out, not a choice. */
        val allowedMinutes: IntRange = 1..1440
        internal const val lateDefaultsKey = "hl.medications.reminderLateMinutes"
        internal const val missedDefaultsKey = "hl.medications.reminderMissedMinutes"

        val current: MedicationReminderThresholds
            get() = current(UserDefaults.standard)

        fun current(defaults: UserDefaults) = MedicationReminderThresholds(
            lateMinutes = stored(lateDefaultsKey, defaults) ?: standard.lateMinutes,
            missedMinutes = stored(missedDefaultsKey, defaults) ?: standard.missedMinutes,
        )

        /** A side the server leaves out, or says something impossible about, has its default again. */
        fun record(lateMinutes: Int?, missedMinutes: Int?, defaults: UserDefaults = UserDefaults.standard) {
            store(valid(lateMinutes), lateDefaultsKey, defaults)
            store(valid(missedMinutes), missedDefaultsKey, defaults)
        }

        /** They described the last server. */
        fun forget(defaults: UserDefaults = UserDefaults.standard) {
            defaults.removeObject(forKey = lateDefaultsKey)
            defaults.removeObject(forKey = missedDefaultsKey)
        }

        private fun valid(minutes: Int?): Int? = minutes?.takeIf { it in allowedMinutes }

        private fun stored(key: String, defaults: UserDefaults): Int? = if (defaults.contains(key)) valid(defaults.integer(forKey = key)) else null

        private fun store(value: Int?, key: String, defaults: UserDefaults) {
            if (value != stored(key, defaults) || value == null && defaults.contains(key)) defaults.set(value, forKey = key)
        }
    }
}

/** The answer of `GET /api/settings/reminder-thresholds`. One without the other still counts. */
@Serializable
data class ReminderThresholdsResponse(val lateMinutes: Int? = null, val missedMinutes: Int? = null)
