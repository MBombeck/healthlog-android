package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.stores.DeviceLocalSetupState
import dev.healthlog.android.stores.HKReadiness
import dev.healthlog.android.stores.OnboardingStep
import dev.healthlog.android.stores.PostAuthenticationRoute
import dev.healthlog.android.stores.PostAuthenticationRouteInput.CachedCompletion
import dev.healthlog.android.stores.PostAuthenticationRouteInput.ServerCompletion
import dev.healthlog.android.stores.PostAuthenticationRouteResolver
import dev.healthlog.android.stores.PostAuthenticationSetupScope
import dev.healthlog.android.util.InMemoryUserDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Whether the account is done says nothing about this phone. Health data and
 * notifications are asked for on a phone that never was, whatever the account
 * says; the questions about the account are never asked twice.
 */
class DeviceLocalSetupRoutingTests {
    private fun resolve(server: ServerCompletion) = PostAuthenticationRouteResolver.resolve(server = server, cache = CachedCompletion.Absent)

    @Test
    fun `a finished account on a new phone is still asked for the half of the phone`() {
        val defaults = InMemoryUserDefaults()
        assertFalse(HKReadiness.hasEverRequestedAuthorization("owner-a", defaults))
        assertEquals(PostAuthenticationRoute.authenticatedShell, resolve(ServerCompletion.completed))
        val scope = PostAuthenticationRouteResolver.setupScope(accountSetupComplete = true, deviceLocalSetup = DeviceLocalSetupState.outstanding)
        assertEquals(PostAuthenticationSetupScope.deviceLocalOnly, scope)
        assertTrue(OnboardingStep.healthKit in OnboardingFlowRoute.activeRoute(scope))
    }

    @Test
    fun `the scope narrows a finished account by exactly one question`() {
        val expected = listOf(
            // A finished account owes what this phone owes, and what cannot be read is no work.
            Triple(true, DeviceLocalSetupState.outstanding, PostAuthenticationSetupScope.deviceLocalOnly),
            Triple(true, DeviceLocalSetupState.complete, PostAuthenticationSetupScope.none),
            Triple(true, DeviceLocalSetupState.unknown, PostAuthenticationSetupScope.none),
            // An unfinished one owes everything.
            Triple(false, DeviceLocalSetupState.outstanding, PostAuthenticationSetupScope.full),
            Triple(false, DeviceLocalSetupState.complete, PostAuthenticationSetupScope.full),
            Triple(false, DeviceLocalSetupState.unknown, PostAuthenticationSetupScope.full),
        )
        assertEquals("every answer of the phone with both of the account", 2 * DeviceLocalSetupState.entries.size, expected.size)
        for ((account, device, scope) in expected) {
            assertEquals("account $account, phone $device", scope, PostAuthenticationRouteResolver.setupScope(accountSetupComplete = account, deviceLocalSetup = device))
        }
    }

    @Test
    fun `each step says what it sets up, and only two are about the phone`() {
        val phone = listOf(OnboardingStep.healthKit, OnboardingStep.notifications)
        val nowhere = listOf(OnboardingStep.checkingCompletion, OnboardingStep.completionUnavailable, OnboardingStep.serverSetup, OnboardingStep.done)
        for (step in OnboardingStep.entries) {
            val expected = when (step) {
                in phone -> OnboardingFlowRoute.Scope.deviceLocal
                in nowhere -> OnboardingFlowRoute.Scope.transient
                else -> OnboardingFlowRoute.Scope.accountLevel
            }
            assertEquals("$step", expected, OnboardingFlowRoute.scope(of = step))
        }
    }

    @Test
    fun `the half of the phone is its two steps and nothing of the account`() {
        val scope = PostAuthenticationSetupScope.deviceLocalOnly
        assertEquals(listOf(OnboardingStep.healthKit, OnboardingStep.notifications), OnboardingFlowRoute.activeRoute(scope))
        // Counted is what is walked: step 1 of 2, not 4 of 8.
        val progress = OnboardingFlowRoute.progress(OnboardingStep.healthKit, setupScope = scope)
        assertEquals(listOf(1, 2), listOf(progress.position, progress.total))
        assertNull(OnboardingFlowRoute.previousStep(from = OnboardingStep.healthKit, setupScope = scope))
        assertEquals(OnboardingStep.healthKit, OnboardingFlowRoute.previousStep(from = OnboardingStep.notifications, setupScope = scope))
    }

    @Test
    fun `who names no scope gets the whole route`() {
        assertEquals(OnboardingFlowRoute.activeRoute(PostAuthenticationSetupScope.full), OnboardingFlowRoute.activeRoute())
    }

    @Test
    fun `a phone that was asked before is not asked again, and another account on it is`() {
        val defaults = InMemoryUserDefaults()
        HKReadiness.markAuthorizationRequested("owner-a", defaults)
        assertTrue(HKReadiness.hasEverRequestedAuthorization("owner-a", defaults))
        assertFalse(HKReadiness.hasEverRequestedAuthorization("owner-b", defaults))
        val state = OnboardingFlowRoute.deviceLocalSetupState(includesHealthKit = true, healthKitRequested = true, notificationPermissionOpen = null)
        assertEquals(PostAuthenticationSetupScope.none, PostAuthenticationRouteResolver.setupScope(accountSetupComplete = true, deviceLocalSetup = state))
    }

    @Test
    fun `an account the server calls unfinished walks the whole route`() {
        assertEquals(PostAuthenticationRoute.setup, resolve(ServerCompletion.incomplete))
        val route = OnboardingFlowRoute.activeRoute()
        for (step in listOf(OnboardingStep.healthKit, OnboardingStep.notifications, OnboardingStep.aiSource, OnboardingStep.anamnesis, OnboardingStep.baselineProfile)) {
            assertTrue("$step", step in route)
        }
    }

    @Test
    fun `a lookup without an answer is asked again, never guessed`() {
        assertEquals(PostAuthenticationRoute.retryCompletionLookup, resolve(ServerCompletion.unavailable))
    }
}
