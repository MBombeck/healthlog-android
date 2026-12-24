package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertTrue
import org.junit.Test

/** The two questions a reminder needs, before the system asks them. */
class ReminderPermissionCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    @Test
    fun notifications() {
        val screen = capture("reminder-permission") {
            Sheet(Unit, onDismiss = {}) { NotificationsPermissionStep(OnboardingPermissionOutcome.idle, onAllow = {}, onOpenSettings = {}, onNext = {}, onSkip = {}) }
        }
        assertTrue(screen.elements.any { it.id == "onboarding.notifications.allow" })
    }

    @Test
    fun declined() {
        val screen = capture("reminder-permission-declined") {
            Sheet(Unit, onDismiss = {}) { NotificationsPermissionStep(OnboardingPermissionOutcome.declined, onAllow = {}, onOpenSettings = {}, onNext = {}, onSkip = {}) }
        }
        assertTrue(screen.elements.any { it.id == "onboarding.notifications.denied" } && screen.elements.any { it.id == "onboarding.notifications.openSettings" })
    }

    @Test
    fun onTime() {
        val screen = capture("reminder-permission-on-time") { Sheet(Unit, onDismiss = {}) { OnTimePermissionStep(onAllow = {}, onSkip = {}) } }
        assertTrue(screen.elements.any { it.id == "onboarding.onTime.allow" })
    }
}
