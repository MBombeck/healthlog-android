package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.models.User
import dev.healthlog.android.services.ServerReachabilityProbe.Outcome
import dev.healthlog.android.stores.AuthStore.Phase
import dev.healthlog.android.stores.OnboardingDraftStore
import dev.healthlog.android.stores.OnboardingStep
import dev.healthlog.android.stores.ServerAddressDraft
import dev.healthlog.android.stores.WebLoginAvailability
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.ServerAccessHeader
import dev.healthlog.android.util.ServerAccessHeaders
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules of the setup without a page. Cases of `OnboardingBackNavTests`,
 * `LoginBounceRoutingTests`, `NoServerRecoveryTests`, `PasskeyCTAVisibilityTests`,
 * `OnboardingServerOfflineTests`, `ServerAddressCheckTests` and
 * `RegistrationEmailValidatorTests`.
 */
class OnboardingRulesTest {
    private val authenticating = Phase.Authenticating(User(id = "user-a", createdAt = Instant.EPOCH))

    // MARK: - The route

    @Test
    fun `address and sign-in lead to each other, and nothing leads back over the sign-in`() {
        assertEquals(OnboardingStep.serverURL, OnboardingFlowRoute.previousStep(from = OnboardingStep.auth))
        assertEquals(OnboardingStep.welcome, OnboardingFlowRoute.previousStep(from = OnboardingStep.serverURL))
        for (step in listOf(OnboardingStep.welcome, OnboardingStep.checkingCompletion, OnboardingStep.completionUnavailable, OnboardingStep.done)) {
            assertNull("$step", OnboardingFlowRoute.previousStep(from = step))
        }
    }

    @Test
    fun `the progress counts the steps that are walked and names no number in its label`() {
        val route = OnboardingFlowRoute.activeRoute()
        assertEquals(8, route.size)
        route.forEachIndexed { index, step ->
            val progress = OnboardingFlowRoute.progress(step)
            assertEquals(index + 1, progress.position)
            assertEquals((index + 1) / 8.0, progress.fraction, 0.0001)
            assertTrue(progress.label.none { it.isDigit() })
        }
        assertEquals(3, OnboardingFlowRoute.progress(OnboardingStep.checkingCompletion).position)
        assertEquals(1.0, OnboardingFlowRoute.progress(OnboardingStep.done).fraction, 0.0001)
    }

    /** Whoever signed out over the locked page left them behind, and the values of the headers are secrets. */
    @Test
    fun `what was typed in the settings does not wait for the next account`() {
        val draft = OnboardingDraftStore()
        draft.settingsAccessHeaderRows = listOf(ServerAddressDraft.Row("X-Access", "left behind"))
        draft.changeServerAddress = "https://other.example.org"
        draft.inviteToken = "kept"
        draft.prepareForAppearance(phase = Phase.Unauthenticated)
        assertNull(draft.settingsAccessHeaderRows)
        assertNull(draft.changeServerAddress)
        assertEquals("the walk itself goes on", "kept", draft.inviteToken)
    }

    @Test
    fun `without an address the sign-in is the question for the address`() {
        assertEquals(OnboardingStep.serverURL, OnboardingFlowRoute.resolveStep(OnboardingStep.auth, hasServerAddress = false))
        assertEquals(OnboardingStep.auth, OnboardingFlowRoute.resolveStep(OnboardingStep.auth, hasServerAddress = true))
        assertEquals(OnboardingStep.welcome, OnboardingFlowRoute.resolveStep(OnboardingStep.welcome, hasServerAddress = false))
    }

    @Test
    fun `an accepted session never shows a step before the sign-in again`() {
        for (step in listOf(OnboardingStep.welcome, OnboardingStep.serverURL, OnboardingStep.auth)) {
            assertEquals(OnboardingStep.checkingCompletion, OnboardingFlowRoute.resolveStep(step, hasServerAddress = false, phase = authenticating))
            assertTrue(OnboardingFlowRoute.shouldResolvePostAuthenticationRoute(step, authenticating))
            assertFalse(OnboardingFlowRoute.shouldResolvePostAuthenticationRoute(step, Phase.Unauthenticated))
        }
        // The retry asks again, a lookup under way does not.
        assertTrue(OnboardingFlowRoute.shouldResolvePostAuthenticationRoute(OnboardingStep.completionUnavailable, authenticating))
        assertFalse(OnboardingFlowRoute.shouldResolvePostAuthenticationRoute(OnboardingStep.checkingCompletion, authenticating))
    }

    // MARK: - The ways in

    @Test
    fun `beside the browser the password form stays closed until somebody opens it`() {
        val asking = AuthStepFormVisibility(prefersWebHandoff = true, availability = WebLoginAvailability.probing, latched = false)
        assertTrue(asking.showsEmailSection)
        // The answer may still come, so the form must not keep itself open.
        assertFalse(asking.mayLatchOnAppear)

        val browser = asking.copy(availability = WebLoginAvailability.available)
        assertTrue(browser.showsWebHandoffCTA)
        assertFalse(browser.showsEmailSection)
        assertTrue(browser.copy(latched = true).showsEmailSection)

        val none = asking.copy(availability = WebLoginAvailability.unavailable)
        assertFalse(none.showsWebHandoffCTA)
        assertTrue(none.mayLatchOnAppear && none.showsEmailSection)
        assertFalse(browser.copy(passkeySupported = true).showsPasskeyCTA)
        assertTrue(AuthStepFormVisibility.revealCarriesFocus(wasShowing = false))
        assertFalse(AuthStepFormVisibility.revealCarriesFocus(wasShowing = true))
    }

    @Test
    fun `a sign-in never speaks of stored values`() {
        val offline = HLError.Offline.signInFacingDescription
        assertEquals("auth.error.unreachable", offline)
        assertEquals(offline, HLError.Network(HLError.Underlying.DnsFailure).signInFacingDescription)
        assertEquals("Connection took too long. Please try again.", HLError.Network(HLError.Underlying.Timeout).signInFacingDescription)
        assertEquals("Wrong code", HLError.Unknown("Wrong code").signInFacingDescription)
        assertEquals("Wrong password", HLError.Server(401, null, "Wrong password").signInFacingDescription)
    }

    // MARK: - A new account

    @Test
    fun `an address needs one at sign and a domain`() {
        for (valid in listOf("anna@healthlog.dev", "anna+release@mail.healthlog.dev", "ANNA@HEALTHLOG.DEV", " anna@healthlog.dev ")) {
            assertTrue(valid, RegistrationEmailValidator.isValid(valid))
        }
        for (invalid in listOf("anna@healthlog", "anna.healthlog.dev", "anna@@healthlog.dev", "", "   ", "anna@.com")) {
            assertFalse(invalid, RegistrationEmailValidator.isValid(invalid))
        }
    }

    @Test
    fun `the first field the server would refuse is named, in the order of the form`() {
        fun issue(email: String = "anna@healthlog.dev", username: String = "anna_1", password: String = "correct horse", setup: Boolean = false, token: String = "") =
            RegistrationFormRules.firstIssue(email, username, password, setup, token)
        assertNull(issue())
        assertEquals(RegistrationFormRules.Issue.email, issue(email = "anna", username = "", password = ""))
        for (name in listOf("ab", "Alex Example", "ärzte", "managed-anna", "a".repeat(31))) assertEquals(name, RegistrationFormRules.Issue.username, issue(username = name))
        assertEquals(RegistrationFormRules.Issue.password, issue(password = "elf Zeichen"))
        // Eleven letters, although they are more than twelve UTF-16 units.
        assertEquals(RegistrationFormRules.Issue.password, issue(password = "👩‍👩‍👧‍👦".repeat(11)))
        assertEquals(RegistrationFormRules.Issue.setupToken, issue(setup = true, token = " "))
        assertNull(issue(setup = true, token = "token"))
        assertTrue(RegistrationFormRules.isSetupRequiredRefusal(HLError.Server(403, "auth.register.setup_required", "")))
        assertFalse(RegistrationFormRules.isSetupRequiredRefusal(HLError.Server(403, null, "")))
    }

    // MARK: - The address

    @Test
    fun `every answer of the server has its state`() {
        assertEquals(ServerURLStepState.ProbeState.Reachable, ServerURLStepState.probeState(Outcome.Reachable))
        assertEquals(ServerURLStepState.ProbeState.Starting, ServerURLStepState.probeState(Outcome.ServerStarting))
        for (failed in listOf(Outcome.MalformedURL, Outcome.NotHealthLogServer, Outcome.UnexpectedStatus(500), Outcome.TransportFailure("x"))) {
            assertTrue("$failed", ServerURLStepState.probeState(failed) is ServerURLStepState.ProbeState.Unreachable)
        }
        val redirected = ServerURLStepState.probeState(Outcome.RedirectedToOtherHost("login.example.org")) as ServerURLStepState.ProbeState.Unreachable
        assertTrue(redirected.message, "login.example.org" in redirected.message)
    }

    @Test
    fun `a server that is away locks nobody out, but the address has to be valid`() {
        assertTrue(ServerURLStepState.allowsOfflineProceed(probeFailed = true, hasValidatedURL = true))
        assertFalse(ServerURLStepState.allowsOfflineProceed(probeFailed = true, hasValidatedURL = false))
        assertFalse(ServerURLStepState.allowsOfflineProceed(probeFailed = false, hasValidatedURL = true))
    }

    @Test
    fun `a preset adds the names that are missing, and an error counts from one`() {
        val rows = ServerAccessHeadersEditor.add(ServerAccessHeaders.Preset.cloudflareAccess, to = listOf(ServerAddressDraft.Row("cf-access-client-id", "a")))
        assertEquals(listOf("cf-access-client-id", "CF-Access-Client-Secret"), rows.map { it.name })
        assertEquals(listOf(ServerAccessHeader("cf-access-client-id", "a"), ServerAccessHeader("CF-Access-Client-Secret", "")), ServerAccessHeadersEditor.headers(from = rows))
        assertEquals("Header 2 needs a value.", ServerAccessHeadersEditor.saveFailureMessage(ServerAccessHeaders.ValidationError.EmptyValue(index = 1)))
    }
}
