package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.stores.HealthAccessRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The question about a permission has three ends, and only one of them moves the setup on. */
class OnboardingPermissionOutcomeTests {
    private fun answered(answer: OnboardingPermissionOutcome) = OnboardingPermissionRequest().also { it.settle(answer, checkNotNull(it.begin())) }

    // MARK: - What an answer is

    @Test
    fun `a no to notifications is a decision, not an error`() {
        assertEquals(OnboardingPermissionOutcome.declined, OnboardingPermissionOutcome.notifications(granted = false))
        assertEquals(OnboardingPermissionOutcome.granted, OnboardingPermissionOutcome.notifications(granted = true))
    }

    /** iOS cannot tell a no from a yes here. Health Connect says what it allows. */
    @Test
    fun `Health Connect says no, and a no is not a failure`() {
        assertEquals(OnboardingPermissionOutcome.granted, OnboardingPermissionOutcome.healthKit(HealthAccessRequest.Answer.granted))
        assertEquals(OnboardingPermissionOutcome.declined, OnboardingPermissionOutcome.healthKit(HealthAccessRequest.Answer.declined))
        assertEquals(OnboardingPermissionOutcome.failed, OnboardingPermissionOutcome.healthKit(HealthAccessRequest.Answer.failed))
    }

    // MARK: - One at a time

    @Test
    fun `a second tap starts nothing while a request is under way`() {
        val request = OnboardingPermissionRequest()
        val first = checkNotNull(request.begin())
        assertTrue(request.isRequesting)
        assertNull(request.begin())
        assertTrue(request.settle(OnboardingPermissionOutcome.granted, first))
        assertFalse(request.isRequesting)
    }

    @Test
    fun `after an answer it can be asked again, and the last verdict is gone`() {
        val request = OnboardingPermissionRequest()
        val first = checkNotNull(request.begin())
        request.settle(OnboardingPermissionOutcome.failed, first)
        assertEquals(OnboardingPermissionOutcome.failed, request.outcome)
        val retry = checkNotNull(request.begin())
        assertNotEquals(first, retry)
        assertEquals(OnboardingPermissionOutcome.idle, request.outcome)
    }

    // MARK: - None lands late

    @Test
    fun `an old token publishes nothing`() {
        val request = OnboardingPermissionRequest()
        val stale = checkNotNull(request.begin())
        request.invalidate()
        val fresh = checkNotNull(request.begin())
        assertFalse(request.settle(OnboardingPermissionOutcome.granted, stale))
        assertEquals(OnboardingPermissionOutcome.idle, request.outcome)
        assertTrue(request.settle(OnboardingPermissionOutcome.declined, fresh))
        assertEquals(OnboardingPermissionOutcome.declined, request.outcome)
    }

    @Test
    fun `leaving the page drops the request and the last answer`() {
        val request = OnboardingPermissionRequest()
        val token = checkNotNull(request.begin())
        request.settle(OnboardingPermissionOutcome.declined, token)
        assertTrue(request.needsAnAnswer)
        request.invalidate()
        assertEquals(OnboardingPermissionOutcome.idle, request.outcome)
        assertFalse(request.isRequesting || request.needsAnAnswer)
        assertFalse(request.settle(OnboardingPermissionOutcome.granted, token))
    }

    @Test
    fun `an answer nobody asked for changes nothing`() {
        val request = OnboardingPermissionRequest()
        assertFalse(request.settle(OnboardingPermissionOutcome.granted, 1))
        assertEquals(OnboardingPermissionOutcome.idle, request.outcome)
        assertFalse(request.advancesWithoutTheUser)
    }

    // MARK: - Only one answer moves on

    @Test
    fun `only a yes moves on by itself`() {
        for (answer in OnboardingPermissionOutcome.entries) {
            assertEquals("$answer", answer == OnboardingPermissionOutcome.granted, answered(answer).advancesWithoutTheUser)
        }
    }

    @Test
    fun `a no and a failure both keep the person on the page`() {
        val stays = setOf(OnboardingPermissionOutcome.declined, OnboardingPermissionOutcome.failed)
        for (answer in OnboardingPermissionOutcome.entries) assertEquals("$answer", answer in stays, answered(answer).needsAnAnswer)
    }
}

// omitted: overrideIsAbsentWithoutTheArgument: there is no such seam, a test answers in the place of the system
// omitted: outcomeCopyKeysResolve, healthKitCopyClaimsNoReadGrant: strings.py checks every key, and the captures show the words
