package dev.healthlog.android.services

import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized

/**
 * "Hide content in notifications": a notification then says only that there is
 * something, and nothing about a dose or a value reaches the history the
 * system keeps. Off unless somebody turns it on.
 */
object NotificationContentPrivacy {
    internal const val hideContentKey = LockScreenPrivacy.hideNotificationContentKey

    enum class Kind {
        /** A reminder of any kind. */
        reminder,

        /** Something about the person's health data: a recorded dose, a low supply. */
        healthData,
        generic,
    }

    /** What a notification says. A tuple in Swift. */
    data class Text(val title: String, val body: String)

    fun isOn(defaults: UserDefaults = UserDefaults.standard): Boolean = defaults.bool(forKey = hideContentKey)

    fun set(on: Boolean, defaults: UserDefaults = UserDefaults.standard) = defaults.set(on, forKey = hideContentKey)

    fun neutralText(`for`: Kind): Text {
        val title = localized("notif.privacy.neutral.title")
        return when (`for`) {
            Kind.reminder -> Text(title, localized("notif.privacy.neutral.reminder"))
            Kind.healthData -> Text(title, localized("notif.privacy.neutral.healthData"))
            Kind.generic -> Text(title, localized("notif.privacy.neutral.generic"))
        }
    }

    /** [text] as it may be shown: the neutral one while the switch is on. */
    fun apply(to: Text, kind: Kind, isOn: Boolean = isOn()): Text = if (isOn) neutralText(kind) else to
}

// omitted: kind, MEDICATION_INTAKE_RECORDED, DATA_CHANGED, MEDICATION_LOW_STOCK, THRESHOLD_NUDGE, MOOD_REMINDER, MEASUREMENT_REMINDER, _REMINDER: read the kind off a push of Apple; what this app shows says its kind itself
// omitted: scrubbed: rewrites a push of Apple before it is shown
