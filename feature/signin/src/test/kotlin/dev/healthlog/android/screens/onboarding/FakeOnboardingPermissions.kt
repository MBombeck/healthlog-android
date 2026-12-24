package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.models.HealthKitBackfillWindow

/** Answers in the place of the system. */
class FakeOnboardingPermissions(
    private val health: OnboardingPermissionOutcome = OnboardingPermissionOutcome.granted,
    private val detours: Set<OnboardingPermissions.HealthDetour> = emptySet(),
    private val notifications: Boolean = true,
    override val owesOnTime: Boolean = false,
    override val notificationPermissionIsOpen: Boolean = false,
) : OnboardingPermissions {
    val asked = mutableListOf<String>()

    override suspend fun connectHealth(window: HealthKitBackfillWindow): OnboardingPermissionOutcome {
        asked += "health ${window.rawValue}"
        return health
    }

    override suspend fun healthDetours() = detours

    override suspend fun requestNotifications(): Boolean {
        asked += "notifications"
        return notifications
    }

    override fun openNotificationSettings() {
        asked += "settings"
    }

    override fun requestOnTime() {
        asked += "onTime"
    }

    override fun skipOnTime() {
        asked += "onTime later"
    }
}
