package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.stores.DeviceLocalSetupState
import dev.healthlog.android.stores.OnboardingStep
import dev.healthlog.android.stores.PostAuthenticationRouteResolver
import dev.healthlog.android.stores.PostAuthenticationSetupScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A phone that cannot run Health Connect walks no step for it. On iOS that is the iPad. */
class OnboardingWithoutHealthKitRouteTests {
    private val whole = listOf(
        OnboardingStep.welcome, OnboardingStep.serverURL, OnboardingStep.auth, OnboardingStep.healthKit, OnboardingStep.notifications,
        OnboardingStep.aiSource, OnboardingStep.anamnesis, OnboardingStep.baselineProfile,
    )

    @Test
    fun `with Health Connect the route is whole`() {
        assertEquals(whole, OnboardingFlowRoute.activeRoute())
        assertEquals(whole, OnboardingFlowRoute.activeRoute(includesHealthKit = true))
    }

    @Test
    fun `without it the step is missing, and behind the sign-in stand the notifications`() {
        assertEquals(whole - OnboardingStep.healthKit, OnboardingFlowRoute.activeRoute(includesHealthKit = false))
        assertEquals(OnboardingStep.notifications, OnboardingFlowRoute.firstPostAuthenticationStep(includesHealthKit = false))
        assertEquals(OnboardingStep.healthKit, OnboardingFlowRoute.firstPostAuthenticationStep(includesHealthKit = true))
    }

    @Test
    fun `the half of the phone is then the notifications alone`() {
        val scope = PostAuthenticationSetupScope.deviceLocalOnly
        assertEquals(listOf(OnboardingStep.notifications), OnboardingFlowRoute.activeRoute(scope, includesHealthKit = false))
        assertEquals(listOf(OnboardingStep.healthKit, OnboardingStep.notifications), OnboardingFlowRoute.activeRoute(scope, includesHealthKit = true))
    }

    @Test
    fun `back never crosses the sign-in`() {
        assertNull(OnboardingFlowRoute.previousStep(from = OnboardingStep.notifications, includesHealthKit = false))
        assertEquals(OnboardingStep.healthKit, OnboardingFlowRoute.previousStep(from = OnboardingStep.notifications, includesHealthKit = true))
        assertEquals(OnboardingStep.notifications, OnboardingFlowRoute.previousStep(from = OnboardingStep.aiSource, includesHealthKit = false))
        assertNull(OnboardingFlowRoute.previousStep(from = OnboardingStep.healthKit, includesHealthKit = true))
    }

    @Test
    fun `counted are the steps this phone walks`() {
        val with = OnboardingFlowRoute.progress(OnboardingStep.notifications)
        val without = OnboardingFlowRoute.progress(OnboardingStep.notifications, includesHealthKit = false)
        assertEquals(listOf(5, 8, 4, 7), listOf(with.position, with.total, without.position, without.total))
    }

    @Test
    fun `without Health Connect the phone owes the question about notifications, and what cannot be read is no work`() {
        fun state(healthKit: Boolean, requested: Boolean?, open: Boolean?) =
            OnboardingFlowRoute.deviceLocalSetupState(includesHealthKit = healthKit, healthKitRequested = requested, notificationPermissionOpen = open)
        assertEquals(DeviceLocalSetupState.outstanding, state(healthKit = false, requested = null, open = true))
        assertEquals(DeviceLocalSetupState.complete, state(healthKit = false, requested = null, open = false))
        assertEquals(DeviceLocalSetupState.unknown, state(healthKit = false, requested = null, open = null))
        // With it the page of Health Connect answers.
        assertEquals(DeviceLocalSetupState.complete, state(healthKit = true, requested = true, open = true))
        assertEquals(DeviceLocalSetupState.outstanding, state(healthKit = true, requested = false, open = null))
        assertEquals(DeviceLocalSetupState.unknown, state(healthKit = true, requested = null, open = null))
        val scope = PostAuthenticationRouteResolver.setupScope(accountSetupComplete = true, deviceLocalSetup = state(healthKit = false, requested = null, open = true))
        assertEquals(PostAuthenticationSetupScope.deviceLocalOnly, scope)
        assertEquals(listOf(OnboardingStep.notifications), OnboardingFlowRoute.activeRoute(scope, includesHealthKit = false))
    }
}
