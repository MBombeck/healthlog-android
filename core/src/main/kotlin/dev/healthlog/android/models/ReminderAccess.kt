package dev.healthlog.android.models

/**
 * Whether a reminder would reach the person, asked as abilities and not as
 * permissions: a hint goes by itself, whichever way it was settled.
 */
data class ReminderAccess(
    /** The app may show notifications. */
    val showsNotifications: Boolean,
    /** The kind of notification a dose uses is not switched off. */
    val showsDoses: Boolean,
    /** `canScheduleExactAlarms()`: by "Alarms & reminders" or by the exemption from the battery saving. */
    val ringsOnTime: Boolean,
    /** "Restricted" in the battery settings of the app. Then almost no alarm comes through. */
    val isBatteryRestricted: Boolean,
    /** The same as [showsDoses] for critical ones, which have a kind of their own. True as well while there is none. */
    val showsCriticalDoses: Boolean = true,
    /** There are critical ones, and the phone is set so that no alarm of theirs makes a sound. */
    val silencesCriticalDoses: Boolean = false,
) {
    /** What stands in the way, the one to settle first. Never more than one at a time. */
    enum class Obstacle { notificationsOff, dosesOff, batteryRestricted, criticalSilent, notOnTime }

    val obstacle: Obstacle?
        get() = when {
            !showsNotifications -> Obstacle.notificationsOff
            !showsDoses || !showsCriticalDoses -> Obstacle.dosesOff
            isBatteryRestricted -> Obstacle.batteryRestricted
            silencesCriticalDoses -> Obstacle.criticalSilent
            !ringsOnTime -> Obstacle.notOnTime
            else -> null
        }

    /** A reminder is shown, on time or not. */
    val delivers: Boolean
        get() = showsNotifications && showsDoses && showsCriticalDoses
}
