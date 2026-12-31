package dev.healthlog.android.app

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.components.HealthKitConnectBanner
import dev.healthlog.android.designsystem.HLEnvironment
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.models.SetupFeature
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.HealthSync
import dev.healthlog.android.services.HealthSyncProgress
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AppRouter
import dev.healthlog.android.stores.HKReadiness
import dev.healthlog.android.stores.connectHealthSync
import dev.healthlog.android.testing.AppWords
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.Bundle
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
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

/**
 * The start page of a signed-in person and the way to Health Connect from it:
 * the browser, the lock of the app that falls while somebody is there, the
 * dialog of the system, a no, and a try that comes to nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "en-rUS-w402dp-h874dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HealthConnectionTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(EmptyActivity).around(AppWords()).around(compose)

    private val server = MockWebServer()
    private val requests = CopyOnWriteArrayList<String>()
    private val defaults = InMemoryUserDefaults(mapOf(FirstLoginSyncBanner.completedDefaultsKey to true))
    private val phone = Phone()

    /** What the system was asked to show, and what the person allows there. */
    private val shown = mutableListOf<String>()
    private var allows = setOf("steps", "background")
    private val system = object : ActivityResultRegistryOwner {
        override val activityResultRegistry: ActivityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                if (input is Intent) {
                    shown += "page ${input.action}"
                    dispatchResult(requestCode, ActivityResult(Activity.RESULT_OK, null))
                } else {
                    shown += "dialog"
                    dispatchResult(requestCode, allows)
                }
            }
        }
    }

    @Before
    fun start() {
        LocaleFormats.current = IcuFormats
        Bundle.main = Bundle(bundleIdentifier = "dev.healthlog.android.debug", isDebug = true)
        UserDefaults.standard = defaults
        KnownServerVersion.record(ServerVersionInfo("1.51.0", features = features), defaults)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += "${request.method} ${request.url.encodedPath}"
                val data = answers[request.url.encodedPath] ?: return MockResponse.Builder().code(404).build()
                return MockResponse.Builder().code(200).setHeader("Content-Type", "application/json").body("""{"data":$data,"error":null}""").build()
            }
        }
        server.start()
    }

    @After
    fun stop() {
        server.close()
        Bundle.main = Bundle()
        UserDefaults.standard = InMemoryUserDefaults()
        HLClock.release()
    }

    private val answers = mapOf(
        "/api/auth/me" to """{"id":"user-1","onboardingTourCompleted":true,"disclaimerAcknowledgedAt":"2026-08-20T10:00:00.000Z"}""",
        "/api/version" to """{"version":"1.51.0","features":[${features.joinToString(",") { "\"$it\"" }}]}""",
        "/api/user/profile" to """{"username":"anna","displayName":"Anna"}""",
        "/api/medications" to "[]",
        "/api/medications/intake" to "[]",
        "/api/setup" to """{"person":{"status":"pending","currentStep":"sources","segments":[],"planned":true,"cardShown":true,"cardDismissed":false,"tasks":[{"id":"source","status":"todo"}]}}""",
    )

    private fun open(): AppContainer {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keychain = InMemoryKeychain(
            mapOf(
                KeychainKey.serverURL to "http://${server.hostName}:${server.port}", KeychainKey.authToken to "bearer-1",
                KeychainKey.refreshToken to "refresh-1", KeychainKey.userID to "user-1",
            ),
        )
        val container = AppContainer(
            environment = AppEnvironment.resolve(keychain),
            keychain = keychain,
            defaults = defaults,
            networkPathMonitor = { it(NetworkPath(true)) },
            openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) },
            openCache = { SWRCache.makeInMemory(context) },
            webAuthenticationDriver = null,
            lockByDefault = false,
        )
        container.connectHealthSync(phone)
        container.activateStoredSession()
        compose.setContent { CompositionLocalProvider(LocalActivityResultRegistryOwner provides system) { HLEnvironment { RootView(container) } } }
        return container
    }

    private fun waitFor(what: String, condition: () -> Boolean) = compose.waitUntil(what, 20_000) {
        compose.waitForIdle()
        condition()
    }

    /** The button of this one notice; the asks of the start page have such a button too. */
    private val notice = hasTestTag("dashboard.asks.row.${HealthKitConnectBanner.kind}")
    private val connectButton = hasTestTag("hl.compactAction.primary") and hasAnyAncestor(notice)

    private fun waitForNode(node: SemanticsMatcher) =
        waitFor("${node.description}; the phone: ${phone.calls}, the server: $requests") { compose.onAllNodes(node).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForTag(tag: String) = waitFor("$tag; the phone: ${phone.calls}, the server: $requests") { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    /** On the button itself, not on the place where it stood: the other answers of the start page move it away from under the finger. */
    private fun tap(node: SemanticsMatcher) {
        waitForNode(node)
        // The action itself would also work below another page or on a button that is off.
        compose.onNode(node).performScrollTo().assertIsDisplayed().assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
    }

    /** With a finger, on the place where it stands: for a page whose answers have all come. */
    private fun touch(node: SemanticsMatcher) {
        waitForNode(node)
        compose.onNode(node).performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
    }

    private fun leaveAndComeBack(seconds: Long) {
        val left = HLClock.now()
        HLClock.hold(left, HLClock.zone())
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        HLClock.hold(left.plusSeconds(seconds), HLClock.zone())
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
    }

    /** The lock takes the pages away while the browser is open. The question waits for the app and is not lost. */
    @Test
    fun `whoever stays in the browser longer than the lock waits is asked once the app is open again`() {
        phone.browser = CompletableDeferred()
        val container = open()
        tap(connectButton)
        waitFor("the browser") { "connect" in phone.calls }
        container.settingsStore.biometricLockEnabled = true
        leaveAndComeBack(seconds = 31)
        waitForTag(RootPrivacyShield.lockedIdentifier)
        phone.browser?.complete(HealthSync.Connection.connected)
        waitFor("the permissions") { "permissions" in phone.calls }
        compose.waitForIdle()
        assertEquals("nothing is asked over the lock", emptyList<String>(), shown)

        // This phone has no lock of its own, so the setting stands for the finger on the sensor.
        container.settingsStore.biometricLockEnabled = false
        leaveAndComeBack(seconds = 1)
        waitFor("the first run") { "begin" in phone.calls }
        assertEquals(listOf("dialog"), shown)
    }

    @Test
    fun `a try that came to nothing is said on the card, and the next one may work`() {
        phone.connection = HealthSync.Connection.cancelled
        open()
        tap(connectButton)
        waitFor("the word") { compose.onAllNodes(hasText("couldn't be connected", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        phone.connection = HealthSync.Connection.connected
        touch(connectButton)
        waitFor("the first run") { "begin" in phone.calls }
    }

    /** The dialog does not come again after two times no. The button says where it leads, and leads there. */
    @Test
    fun `after a no the card leads to the settings of Health Connect`() {
        HKReadiness.markAuthorizationRequested("user-1", defaults)
        phone.owner = "user-1"
        phone.progress.value = HealthSyncProgress(isPaired = true)
        phone.granted = setOf("steps", "background")
        open()
        waitFor("the button") { compose.onAllNodes(connectButton and hasContentDescription(localized("daily.action.open"), substring = true)).fetchSemanticsNodes().isNotEmpty() }
        tap(connectButton)
        waitFor("the first run") { "begin" in phone.calls }
        assertEquals(listOf("page settings"), shown)
        assertTrue("the key is there", "connect" !in phone.calls)
    }

    /** Everything is allowed but reading while the app is closed, and the dialog no longer comes for that alone. */
    @Test
    fun `without the right for the background the settings open when the dialog stays away`() {
        phone.owner = "user-1"
        phone.progress.value = HealthSyncProgress(isConnected = true, problem = HealthSyncProgress.Problem.noBackground)
        allows = setOf("steps")
        phone.granted = setOf("steps", "background")
        open()
        tap(hasTestTag("home.healthSync.connect"))
        waitFor("the first run") { "begin" in phone.calls }
        assertEquals(listOf("dialog", "page settings"), shown)
    }

    /** A row of the setup card that leads to another tab may be done on the way back. */
    @Test
    fun `whoever comes back to the start page finds the setup card asked anew`() {
        val container = open()
        tap(hasTestTag("setup.card.task.source"))
        waitFor("the settings") { container.appRouter.selectedTab == AppRouter.TabIdentifier.more }
        compose.waitForIdle()
        val before = requests.count { it == "GET /api/setup" }
        assertTrue("$requests", before > 0)
        compose.onNodeWithTag("house").performClick()
        waitFor("the state of the setup") { requests.count { it == "GET /api/setup" } > before }
    }

    /** Health Connect and the server's page, as far as the start page needs them. */
    internal class Phone : HealthSync {
        val calls = CopyOnWriteArrayList<String>()
        var connection = HealthSync.Connection.connected

        /** Set: the person is still in the browser. */
        var browser: CompletableDeferred<HealthSync.Connection>? = null
        var owner: String? = null
        var granted = emptySet<String>()

        override fun readiness() = HealthSync.Readiness.ready
        override fun storePages() = listOf(Intent("store"))
        override suspend fun isConnected(ownerID: String?) = owner != null && owner == ownerID

        override suspend fun connect(ownerID: String): HealthSync.Connection {
            calls += "connect"
            val answer = browser?.await() ?: connection
            if (answer == HealthSync.Connection.connected) owner = ownerID
            return answer
        }

        override suspend fun permissions(includingCycle: Boolean): Set<String> {
            calls += "permissions"
            return setOf("steps", "background")
        }

        override val permissionContract = object : ActivityResultContract<Set<String>, Set<String>>() {
            override fun createIntent(context: Context, input: Set<String>) = Intent()
            override fun parseResult(resultCode: Int, intent: Intent?): Set<String> = emptySet()
        }

        override suspend fun grantedPermissions() = granted
        override fun readsAnything(granted: Set<String>) = "steps" in granted
        override fun readsInBackground(granted: Set<String>) = "background" in granted
        override fun settingsPage() = Intent("settings")

        override suspend fun begin(includingCycle: Boolean) {
            calls += "begin"
        }

        override suspend fun sessionBegan(ownerID: String) = Unit
        override fun sessionEnded() = Unit
        override suspend fun disconnect(tellsServer: Boolean) = Unit
        override suspend fun appOpened() = Unit
        override val progress = MutableStateFlow(HealthSyncProgress())
        override suspend fun syncNow() = Unit
        override suspend fun stop() = Unit
        override suspend fun groups() = emptyList<HealthSync.Group>()
        override suspend fun setGroup(kind: HealthSync.Group.Kind, isOn: Boolean) = Unit
        override suspend fun isHistoryLimited() = false
        override fun isSyncAppInstalled() = false
        override fun removeSyncAppPage() = Intent("remove")
        override suspend fun forgetSyncApp() = Unit
        override suspend fun obstacle(): HealthSync.Obstacle? = null
        override fun fix(obstacle: HealthSync.Obstacle) = emptyList<Intent>()
        override suspend fun putOff(obstacle: HealthSync.Obstacle) = Unit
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

    private companion object {
        val features = listOf(HealthSync.serverFeature, HealthSync.connectFeature, SetupFeature.key)
    }
}
