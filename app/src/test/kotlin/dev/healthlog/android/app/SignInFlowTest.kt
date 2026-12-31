package dev.healthlog.android.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.designsystem.HLEnvironment
import dev.healthlog.android.designsystem.HLSheetBar
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AppRouter
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.connectHealthSync
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.Bundle
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized
import dev.healthlog.android.util.localized
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * The whole way through the app with a finger, against a real HTTP server on
 * this machine: welcome, address, trust, a wrong and a right password, the
 * second factor, the medical notice, the tabs, signing out.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "en-rUS-w402dp-h874dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SignInFlowTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(EmptyActivity).around(compose)

    private val server = MockWebServer()
    private val asked = CopyOnWriteArrayList<String>()
    private val keychain = InMemoryKeychain()
    private val defaults = InMemoryUserDefaults(mapOf(FirstLoginSyncBanner.completedDefaultsKey to true))

    @Volatile
    private var acknowledged = false

    @Volatile
    private var asksForCode = false

    @Volatile
    private var lookupFails = false

    @Volatile
    private var versionDelay = 0L

    private val catalogue = Localized.catalogue

    @Before
    fun start() {
        LocaleFormats.current = IcuFormats
        // Its own texts, not the ones a class before this one in the same process left in another language.
        Localized.catalogue = ResourceCatalogue { ApplicationProvider.getApplicationContext<Context>().resources }
        // As in a debug build: a server without a certificate is allowed.
        Bundle.main = Bundle(bundleIdentifier = "dev.healthlog.android.debug", isDebug = true)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked += "${request.method} ${request.url.encodedPath}"
                return answer(request)
            }
        }
        server.start()
    }

    @After
    fun stop() {
        server.close()
        Bundle.main = Bundle()
        Localized.catalogue = catalogue
    }

    private fun json(status: Int, body: String) = MockResponse.Builder().code(status).setHeader("Content-Type", "application/json").body(body).build()
    private fun data(json: String) = json(200, """{"data":$json,"error":null}""")
    private fun refusal(status: Int, message: String) = json(status, """{"data":null,"error":"$message"}""")

    private val session = """{"token":"bearer-1","refreshToken":"refresh-1","user":{"id":"user-1","username":"anna","displayName":"Anna"}}"""

    private fun answer(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
        "/api/auth/registration-status" -> data("""{"registrationEnabled":false}""")
        "/api/auth/oidc/status" -> data("""{"enabled":false}""")
        "/api/auth/login" -> when {
            "correct horse" !in request.body?.utf8().orEmpty() -> refusal(401, "Invalid credentials")
            asksForCode -> json(200, """{"data":null,"error":null,"meta":{"mfaRequired":true,"mfaTicket":"ticket-1","methods":["totp","recovery"]}}""")
            else -> data(session)
        }
        "/api/auth/mfa/verify" -> if ("123456" in request.body?.utf8().orEmpty()) data(session) else refusal(401, "Invalid code")
        "/api/auth/me" -> if (lookupFails) {
            refusal(422, "down")
        } else {
            data("""{"id":"user-1","onboardingTourCompleted":true,"disclaimerAcknowledgedAt":${if (acknowledged) "\"2026-08-20T10:00:00.000Z\"" else "null"}}""")
        }
        "/api/onboarding/disclaimer" -> {
            acknowledged = true
            data("""{"acknowledgedVersion":"2026-06-18"}""")
        }
        "/api/version" -> data("""{"version":"1.50.2","features":[]}""").newBuilder().headersDelay(versionDelay, TimeUnit.MILLISECONDS).build()
        "/api/dashboard/summary" -> data(
            """{"greeting":{"salutation":"Hallo","date":"2026-12-25T18:00:00.000Z"},"compliance":{"scheduledToday":0,"takenToday":0},"metrics":[]}""",
        )
        "/api/user/profile" -> data("""{"username":"anna","displayName":"Anna"}""")
        "/api/medications", "/api/medications/intake" -> data("[]")
        else -> MockResponse.Builder().code(404).build()
    }

    private fun container(lockByDefault: Boolean): AppContainer {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return AppContainer(
            environment = AppEnvironment.resolve(keychain),
            keychain = keychain,
            defaults = defaults,
            networkPathMonitor = { it(NetworkPath(true)) },
            openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) },
            openCache = { SWRCache.makeInMemory(context) },
            webAuthenticationDriver = null,
            lockByDefault = lockByDefault,
        )
    }

    private fun open(lockByDefault: Boolean = true, prepare: (AppContainer) -> Unit = {}): AppContainer {
        val container = container(lockByDefault)
        prepare(container)
        container.activateStoredSession()
        compose.setContent { HLEnvironment { RootView(container) } }
        return container
    }

    private fun waitFor(tag: String) = try {
        compose.waitUntil(tag, 20_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    } catch (error: ComposeTimeoutException) {
        throw AssertionError("$tag never came; asked $asked", error)
    }

    private fun tap(tag: String) {
        waitFor(tag)
        compose.onNodeWithTag(tag).performClick()
    }

    private fun type(label: String, text: String) = compose.onNode(hasSetTextAction() and hasContentDescription(label)).performTextInput(text)

    private fun enterAddress() {
        tap("onboarding.welcome.cta")
        waitFor("onboarding.serverCustom")
        compose.onNodeWithTag("onboarding.serverCustom").performTextInput("http://${server.hostName}:${server.port}")
        tap("onboarding.serverURLContinue")
        waitFor("onboarding.trustboundary.confirm")
        assertNull("nothing is stored before the host was confirmed", keychain.getString(KeychainKey.serverURL))
        tap("onboarding.trustboundary.confirm")
        waitFor("onboarding.passwordLoginCTA")
    }

    @Test
    fun `from the welcome into the app and out again`() {
        val container = open()
        enterAddress()
        type("Email", "anna@example.org")
        type("Password", "wrong")
        tap("onboarding.passwordLoginCTA")
        waitFor("onboarding.auth.errorBanner")

        // The next letter takes the refusal away.
        type("Password", "correct horse")
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("onboarding.auth.errorBanner").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("onboarding.passwordLoginCTA").performScrollTo()
        tap("onboarding.passwordLoginCTA")

        // The medical notice stands before the app, with its sources behind it.
        waitFor("disclaimer.ack.confirm")
        // Up past the button that lies over the foot of the page.
        repeat(5) { compose.onNode(hasScrollAction()).performTouchInput { swipeUp(startY = centerY, endY = top) } }
        compose.onNodeWithTag("disclaimer.ack.sourcesLink").performClick()
        waitFor("sources.hub")
        tap("BackButton")
        tap("disclaimer.ack.confirm")
        waitFor("house")
        assertTrue("$asked", "POST /api/onboarding/disclaimer" in asked)

        // The medications and the summary come from the server without anybody asking for a page.
        compose.waitUntil("$asked", 20_000) { "GET /api/medications" in asked && "GET /api/dashboard/summary" in asked }

        // Each tab keeps its place; a second tap leads back to its root.
        tap("ellipsis")
        tap("more.toolbar.gear")
        tap("settings.hub.account")
        waitFor("more.row.sign_out")
        tap("sparkles")
        waitFor("insights.tabStrip.customize")
        tap("ellipsis")
        waitFor("more.row.sign_out")
        tap("ellipsis")
        waitFor("more.toolbar.gear")

        // The entry in the middle is no place: the picker opens, the tab stays.
        tap("plus.circle")
        tap("capture.picker.row.medication")
        waitFor("meds.empty.addMedication")
        tap("hl.sheet.close")
        assertEquals(AppRouter.TabIdentifier.more, container.appRouter.selectedTab)

        // The medications with their form, from the server's empty list.
        tap("pills")
        waitFor("medications.empty")
        tap("medications.header.addButton")
        waitFor("hl.sheet.confirm")
        tap("hl.sheet.close")
        waitFor("medications.empty")

        tap("ellipsis")
        tap("more.toolbar.gear")
        tap("settings.hub.account")
        tap("more.row.sign_out")
        tap("logout.confirm.signOut")
        waitFor("onboarding.welcome.cta")
        assertEquals(AuthStore.Phase.Unauthenticated, container.authStore.phase)
        assertNull(keychain.getString(KeychainKey.authToken))
        assertNull(keychain.getString(KeychainKey.refreshToken))
        assertEquals(AppRouter.TabIdentifier.home, container.appRouter.selectedTab)
        assertTrue(container.appRouter.morePath.isEmpty())
    }

    /** The page of Health Connect stood there before the server had said what it can do, and its button could only fail. */
    @Test
    fun `a server that cannot connect a phone does not lead to the page of Health Connect`() {
        acknowledged = true
        versionDelay = 500
        val phone = HealthConnectionTest.Phone()
        open { it.connectHealthSync(phone) }
        enterAddress()
        type("Email", "anna@example.org")
        type("Password", "correct horse")
        tap("onboarding.passwordLoginCTA")
        waitFor("house")
        assertTrue("${phone.calls}", phone.calls.isEmpty())
    }

    @Test
    fun `with a second factor, a wrong code first`() {
        asksForCode = true
        acknowledged = true
        val container = open()
        enterAddress()
        type("Email", "anna@example.org")
        type("Password", "correct horse")
        tap("onboarding.passwordLoginCTA")
        waitFor("mfa.codeField")
        // Six digits go out on their own, and a wrong code leaves the field empty for the next.
        compose.onNodeWithTag("mfa.codeField").performTextInput("000000")
        waitFor("mfa.error")
        compose.waitUntil("the field is empty again", 5_000) {
            compose.onAllNodes(hasTestTag("mfa.codeField") and hasText("000000")).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithTag("mfa.codeField").performTextInput("123456")
        waitFor("house")
        assertTrue(container.authStore.phase is AuthStore.Phase.Authenticated)
        assertEquals("bearer-1", keychain.getString(KeychainKey.authToken))
    }

    private fun storeSession() {
        acknowledged = true
        for ((key, value) in listOf(
            KeychainKey.serverURL to "http://${server.hostName}:${server.port}", KeychainKey.authToken to "bearer-1",
            KeychainKey.refreshToken to "refresh-1", KeychainKey.userID to "user-1",
        )) keychain.setString(value, key)
    }

    @Test
    fun `a stored session opens the app without a sign-in`() {
        storeSession()
        open(lockByDefault = false)
        waitFor("house")
        assertTrue(compose.onAllNodesWithTag("onboarding.welcome.cta").fetchSemanticsNodes().isEmpty())
        // What Insights and the pages opened most will need is read ahead.
        compose.waitUntil("$asked", 20_000) { "GET /api/insights/comprehensive" in asked && "GET /api/measurements/series" in asked }
    }

    /** "Adjust" on the card of a check-in and every other door to the coach. */
    @Test
    fun `asking for the coach opens his page once`() {
        storeSession()
        val container = open(lockByDefault = false)
        waitFor("house")
        val coachTitle = localized("Ask the coach")
        assertTrue(compose.onAllNodesWithText(coachTitle).fetchSemanticsNodes().isEmpty())
        compose.runOnUiThread { container.appRouter.requestCoach() }
        compose.waitUntil("the coach", 20_000) {
            compose.waitForIdle()
            compose.onAllNodesWithText(coachTitle).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(AppRouter.TabIdentifier.insights, container.appRouter.selectedTab)
        tap(HLSheetBar.closeIdentifier)
        compose.waitUntil("coach closed", 10_000) {
            compose.waitForIdle()
            compose.onAllNodesWithText(coachTitle).fetchSemanticsNodes().isEmpty()
        }
        tap("house")
        tap("sparkles")
        compose.waitForIdle()
        assertTrue("once is enough", compose.onAllNodesWithText(coachTitle).fetchSemanticsNodes().isEmpty())
    }

    /** Until somebody pulled a page down it stood there for good: nothing else ended the wait. */
    @Test
    fun `the note of the first sync goes once the start page was read`() {
        defaults.removeObject(forKey = FirstLoginSyncBanner.completedDefaultsKey)
        storeSession()
        open(lockByDefault = false)
        waitFor("house")
        // The ring turns without end, and `waitUntil` would let nothing else have its turn.
        val until = System.currentTimeMillis() + 20_000
        while (!defaults.bool(forKey = FirstLoginSyncBanner.completedDefaultsKey) && System.currentTimeMillis() < until) {
            compose.mainClock.advanceTimeBy(100)
            Thread.sleep(20)
            ShadowLooper.idleMainLooper()
        }
        assertTrue("$asked", defaults.bool(forKey = FirstLoginSyncBanner.completedDefaultsKey))
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("sync.firstLogin.done").fetchSemanticsNodes().isEmpty() }
        assertTrue(compose.onAllNodesWithTag("sync.firstLogin.banner").fetchSemanticsNodes().isEmpty())
    }

    /** This phone has no lock of its own, so the way out is to sign out. */
    @Test
    fun `behind the lock nothing of the app is drawn, and one can sign out`() {
        storeSession()
        val container = open()
        waitFor(RootPrivacyShield.lockedIdentifier)
        assertTrue(compose.onAllNodesWithTag("house").fetchSemanticsNodes().isEmpty())
        tap(LockOverlay.signOutButtonIdentifier)
        tap("logout.confirm.signOut")
        waitFor("onboarding.welcome.cta")
        assertEquals(AuthStore.Phase.Unauthenticated, container.authStore.phase)
        assertNull(keychain.getString(KeychainKey.authToken))
    }

    /** Decided at the first start: a screen lock taken off the phone later does not open the records, and one that is added later locks nobody out. */
    @Test
    fun `the lock stays as it was at the first start`() {
        assertTrue(container(lockByDefault = true).settingsStore.biometricLockEnabled)
        assertTrue(container(lockByDefault = false).settingsStore.biometricLockEnabled)
        for (key in defaults.keys) defaults.removeObject(forKey = key)
        assertFalse(container(lockByDefault = false).settingsStore.biometricLockEnabled)
        assertFalse(container(lockByDefault = true).settingsStore.biometricLockEnabled)
    }

    /** The time out of sight decides, and the lock is there before the page is drawn again. */
    @Test
    fun `after more than half a minute away nothing of the app shows before it is unlocked`() {
        storeSession()
        val container = open(lockByDefault = false)
        waitFor("house")
        container.settingsStore.biometricLockEnabled = true
        val activity = compose.activityRule.scenario
        val left = HLClock.now()
        try {
            HLClock.hold(left, HLClock.zone())
            activity.moveToState(Lifecycle.State.CREATED)
            HLClock.hold(left.plusSeconds(29), HLClock.zone())
            activity.moveToState(Lifecycle.State.RESUMED)
            compose.waitForIdle()
            assertTrue(compose.onAllNodesWithTag(RootPrivacyShield.lockedIdentifier).fetchSemanticsNodes().isEmpty())

            activity.moveToState(Lifecycle.State.CREATED)
            HLClock.hold(left.plusSeconds(60), HLClock.zone())
            compose.mainClock.autoAdvance = false
            activity.moveToState(Lifecycle.State.RESUMED)
            repeat(4) { compose.mainClock.advanceTimeByFrame() }
            assertTrue(compose.onAllNodesWithTag("house").fetchSemanticsNodes().isEmpty())
            assertEquals(1, compose.onAllNodesWithTag(RootPrivacyShield.lockedIdentifier).fetchSemanticsNodes().size)
        } finally {
            compose.mainClock.autoAdvance = true
            HLClock.release()
        }
    }

    @Test
    fun `when nobody says whether the setup is done, the app asks again`() {
        lookupFails = true
        acknowledged = true
        open()
        enterAddress()
        type("Email", "anna@example.org")
        type("Password", "correct horse")
        tap("onboarding.passwordLoginCTA")
        waitFor("onboarding.route.retry")
        lookupFails = false
        tap("onboarding.route.retry")
        waitFor("house")
    }

    /** An empty activity to draw in, so the test needs no manifest of its own. */
    private object EmptyActivity : ExternalResource() {
        override fun before() {
            val application = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(application.packageManager).addOrUpdateActivity(
                ActivityInfo().apply {
                    packageName = application.packageName
                    name = ComponentName(application, ComponentActivity::class.java).className
                    theme = android.R.style.Theme_Material_Light_NoActionBar
                },
            )
        }
    }
}
