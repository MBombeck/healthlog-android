package dev.healthlog.android.services

import dev.healthlog.android.util.UserDefaults

/**
 * Whether the names of medications stay out of what a locked phone shows. A
 * choice for this phone, so the server does not know it. Off unless somebody
 * turns it on. The buttons work either way, only the text changes.
 */
object LockScreenPrivacy {
    internal const val hideMedicationNameKey = "hl.privacy.hideMedicationNameOnLockScreen.v1"

    /** The key of [NotificationContentPrivacy]. */
    internal const val hideNotificationContentKey = "hl.privacy.hideNotificationContent.v1"

    /** Also when the whole content is hidden, which hides names too. */
    fun hideMedicationName(defaults: UserDefaults = UserDefaults.standard): Boolean =
        hideMedicationNameSetting(defaults) || defaults.bool(forKey = hideNotificationContentKey)

    /** The switch alone, for the settings. */
    fun hideMedicationNameSetting(defaults: UserDefaults = UserDefaults.standard): Boolean = defaults.bool(forKey = hideMedicationNameKey)

    fun setHideMedicationName(hide: Boolean, defaults: UserDefaults = UserDefaults.standard) = defaults.set(hide, forKey = hideMedicationNameKey)
}

// omitted: appGroupIdentifier, sharedDefaults: everything runs in the process of the app
// omitted: migrateLegacyValueIfNeeded: brings a value of an older iOS version along
