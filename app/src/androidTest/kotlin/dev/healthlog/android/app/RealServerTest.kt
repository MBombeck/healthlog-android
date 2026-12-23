package dev.healthlog.android.app

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.stores.WebLoginAvailability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The installed app against a real HealthLog server without an account, on an
 * emulator: the first account with its setup token, the medical notice, signing
 * out, signing in with the password, and the session after a restart. With the
 * real Keystore, the real databases and a real network.
 *
 * `.github/workflows/server.yml` starts both and passes `server` and `setupToken`.
 */
@RunWith(AndroidJUnit4::class)
class RealServerTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val arguments = InstrumentationRegistry.getArguments()
    private val app get() = compose.activity.application as HealthLogApplication

    private fun waitFor(tag: String) = compose.waitUntil("$tag; error: ${app.container.authStore.lastError?.localizedDescription}", 60_000) {
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }

    private fun tap(tag: String) {
        waitFor(tag)
        compose.onNodeWithTag(tag).performClick()
    }

    private fun type(label: String, text: String) = compose.onNode(hasSetTextAction() and hasContentDescription(label)).performTextInput(text)

    @Test
    fun firstAccountSignOutAndSignIn() {
        tap("onboarding.welcome.cta")
        waitFor("onboarding.serverCustom")
        compose.onNodeWithTag("onboarding.serverCustom").performTextInput(checkNotNull(arguments.getString("server")))
        tap("onboarding.serverURLContinue")
        tap("onboarding.trustboundary.confirm")

        waitFor("onboarding.registerCTA")
        // The question whether an account exists has to be answered before the form asks for the token.
        compose.waitUntil("the server asks for its setup token", 30_000) { app.container.onboardingDraft.setupRequired }
        compose.onNodeWithTag("onboarding.registerCTA").performScrollTo().performClick()
        waitFor("onboarding.registrationSubmit")
        type("Email", EMAIL)
        type("Username", "tester")
        compose.onNode(hasSetTextAction() and hasContentDescription("Password", substring = true)).performTextInput(PASSWORD)
        compose.onNodeWithTag("onboarding.registration.setupToken").performScrollTo().performTextInput(checkNotNull(arguments.getString("setupToken")))
        compose.onNodeWithTag("onboarding.registrationSubmit").performScrollTo().performClick()

        tap("disclaimer.ack.confirm")
        waitFor("house")
        assertTrue(app.container.keychain.getString(KeychainKey.authToken) != null)
        tap("pills")
        waitFor("medications.empty")

        tap("ellipsis")
        tap("more.toolbar.gear")
        tap("settings.hub.account")
        tap("more.row.sign_out")
        tap("logout.confirm.signOut")
        waitFor("onboarding.welcome.cta")
        assertNull(app.container.keychain.getString(KeychainKey.authToken))
        assertNull(app.container.settingsStore.profile)

        // The address is still known, so only the account is asked for.
        tap("onboarding.welcome.cta")
        tap("onboarding.serverURLContinue")
        tap("onboarding.trustboundary.confirm")
        // This server offers its own page in the browser; the password is behind the link.
        compose.waitUntil("the ways in are known", 30_000) {
            listOf("onboarding.webLoginFallback", "onboarding.passwordLoginCTA").any { compose.onAllNodesWithTag(it).fetchSemanticsNodes().isNotEmpty() } &&
                app.container.onboardingDraft.webLoginAvailability != WebLoginAvailability.probing
        }
        if (compose.onAllNodesWithTag("onboarding.webLoginFallback").fetchSemanticsNodes().isNotEmpty()) tap("onboarding.webLoginFallback")
        waitFor("onboarding.passwordLoginCTA")
        type("Email", EMAIL)
        type("Password", PASSWORD)
        compose.onNodeWithTag("onboarding.passwordLoginCTA").performScrollTo().performClick()
        // The notice was confirmed on the server, so it does not come again.
        waitFor("house")
        compose.waitUntil("the profile is loaded", 30_000) { app.container.settingsStore.profile != null }
        assertEquals("tester", app.container.settingsStore.profile?.username)

        // A new window finds the session.
        compose.activityRule.scenario.recreate()
        waitFor("house")
    }

    private companion object {
        const val EMAIL = "tester@example.org"
        const val PASSWORD = "correct horse battery"
    }
}
