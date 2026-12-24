package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.models.HealthKitBackfillWindow

/** The questions of the setup that only the system can ask. `:app` puts them to the phone, a test answers by itself. */
interface OnboardingPermissions {
    /** Connects Health Connect: the key to the server, the dialog of the system, the first run. */
    suspend fun connectHealth(window: HealthKitBackfillWindow): OnboardingPermissionOutcome

    /** What is about to happen on the way there, so nobody is surprised by it. */
    suspend fun healthDetours(): Set<HealthDetour>

    enum class HealthDetour {
        /** The page of the server opens once. */
        browser,

        /** The separate sync app is on this phone and hands over. */
        syncApp,
    }

    /** Swift: `notificationPermissionIsOpen()`. True while the system has not asked yet. */
    val notificationPermissionIsOpen: Boolean

    suspend fun requestNotifications(): Boolean
    fun openNotificationSettings()

    /** "Later" on the page of the notifications. Not asked again by itself, only with a reminder that is new. */
    fun skipNotifications()

    /** Whether a reminder needs a second right to be on time, and nobody was asked for it yet. */
    val owesOnTime: Boolean
    fun requestOnTime()
    fun skipOnTime()
}
