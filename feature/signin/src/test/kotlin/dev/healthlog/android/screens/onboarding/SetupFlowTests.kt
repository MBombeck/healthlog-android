package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.models.HLUnitPreference
import dev.healthlog.android.stores.OnboardingStep
import dev.healthlog.android.stores.PostAuthenticationRoute
import dev.healthlog.android.stores.PostAuthenticationSetupScope
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the setup of the server asks of the pages. Its state, its plan and its walk stand in `SetupStateTest`, `SetupFlowPlanTest` and `SetupFlowModelTest`. */
class SetupFlowTests {
    @Test
    fun `the key decides about the setup of the server, never a version`() {
        assertFalse(setupKeyIsOpen(features = emptyList(), remembered = true))
        assertFalse(setupKeyIsOpen(features = listOf("daily.asks"), remembered = true))
        assertFalse(setupKeyIsOpen(features = null, remembered = false))
        assertTrue(setupKeyIsOpen(features = null, remembered = true))
        assertTrue(setupKeyIsOpen(features = listOf("setup.resolved-state"), remembered = false))
        // The app's own route does not know the step of the server.
        for (scope in listOf(PostAuthenticationSetupScope.full, PostAuthenticationSetupScope.deviceLocalOnly)) {
            assertFalse(OnboardingStep.serverSetup in OnboardingFlowRoute.activeRoute(scope))
        }
        assertFalse(OnboardingStep.serverSetup.isPreAuthentication)
        assertEquals(true, accountSetupComplete(PostAuthenticationRoute.authenticatedShell))
        assertEquals(false, accountSetupComplete(PostAuthenticationRoute.setup))
        assertNull(accountSetupComplete(PostAuthenticationRoute.retryCompletionLookup))
    }

    @Test
    fun `units follow the answer, then the region, and glucose is asked only where it is watched`() {
        assertTrue(SetupUnitsStep.asksGlucose(listOf("sleep", "glucose")))
        assertFalse(SetupUnitsStep.asksGlucose(listOf("sleep")))
        assertEquals(HLUnitPreference.imperial, SetupUnitsStep.unitPreference(answered = "imperial", locale = Locale.GERMANY))
        assertEquals(HLUnitPreference.metric, SetupUnitsStep.unitPreference(answered = null, locale = Locale.GERMANY))
        assertEquals(HLUnitPreference.imperial, SetupUnitsStep.unitPreference(answered = null, locale = Locale.US))
        // The system of units the phone is set to comes before its region.
        assertEquals(HLUnitPreference.metric, SetupUnitsStep.unitPreference(answered = null, locale = Locale.forLanguageTag("en-US-u-ms-metric")))
    }

    @Test
    fun `the answers are the server's words, in its order`() {
        assertEquals(listOf("blood-pressure", "sleep"), SetupAreasStep.ordered(setOf("sleep", "blood-pressure", "nonsense")))
        assertEquals(listOf("blood-pressure", "weight-body", "glucose", "sleep", "mood", "cycle", "activity", "labs", "illness"), SetupAreasStep.areas.map { it.id })
        assertEquals(listOf("me", "someone-else", "both"), SetupWhoStep.targets)
    }
}
