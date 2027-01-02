package dev.healthlog.android.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.TabBarMetrics
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.screens.documents.DocumentIntake
import dev.healthlog.android.screens.documents.LocalDocumentIntake
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.screens.insights.InsightsSpecialPage
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AppRouter
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.server.testClient
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.localized
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** The bar, the picker behind it, and what lies over every page. */
class ShellCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    @Test
    fun more() {
        val screen = capture("shell-more") { AuthenticatedShell(remember { container() }) }
        val tabs = screen.elements.filter { it.id in listOf("house", "pills", "plus.circle", "sparkles", "ellipsis") }
        assertEquals(listOf("house", "pills", "plus.circle", "sparkles", "ellipsis"), tabs.sortedBy { it.frame.x }.map { it.id })
        assertTrue("$tabs", tabs.all { it.frame.width >= 48 && it.frame.height >= 48 })
        // The plus is the disc of the web app, says its name to a screen reader and has no word on the bar.
        val plus = tabs.single { it.id == "plus.circle" }
        assertEquals(TabBarMetrics.actionDiameter.value.toDouble(), plus.frame.width, 0.5)
        assertEquals(TabBarMetrics.actionDiameter.value.toDouble(), plus.frame.height, 0.5)
        assertEquals(localized("Add measurement"), plus.label)
        assertEquals("button", plus.role.lowercase())
        assertTrue("a word under the plus", screen.texts.none { it.text == localized("Log") })
    }

    /** A letter shared from another app: the vault opens over whatever stood there, and nothing goes out before a yes. */
    @Test
    fun sharedFile() {
        val container = container(tab = AppRouter.TabIdentifier.home)
        val intake = DocumentIntake(container, ApplicationProvider.getApplicationContext<Context>())
        val letter = Uri.parse("content://other.app/Arztbrief.pdf")
        shadowOf(ApplicationProvider.getApplicationContext<Context>().contentResolver).registerInputStreamSupplier(letter) { "%PDF-1.4".byteInputStream() }
        intake.sharedArrived(listOf(letter))
        capture("shell-shared-file-loading", before = {
            waitUntil(20_000) {
                waitForIdle()
                onAllNodesWithTag("documents.upload.waiting", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        }) { CompositionLocalProvider(LocalDocumentIntake provides intake) { AuthenticatedShell(container) } }
        assertEquals(AppRouter.TabIdentifier.more, container.appRouter.selectedTab)
    }

    @Test
    fun `the app stands in the share sheet for a letter and for pictures, and for nothing else`() {
        fun offers(action: String, type: String) = ApplicationProvider.getApplicationContext<Context>().run {
            packageManager.queryIntentActivities(Intent(action).setType(type).setPackage(packageName), 0).any { it.activityInfo.name == MainActivity::class.java.name }
        }
        for (action in listOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) {
            assertTrue(offers(action, "application/pdf"))
            assertTrue(offers(action, "image/heic"))
            assertFalse(offers(action, "text/plain"))
            assertFalse(offers(action, "video/mp4"))
        }
    }

    @Test
    fun home() {
        capture("shell-home-loading") { AuthenticatedShell(remember { container(tab = AppRouter.TabIdentifier.home) }) }
    }

    @Test
    fun medications() {
        capture("shell-medications") { AuthenticatedShell(remember { container(tab = AppRouter.TabIdentifier.meds) }) }
    }

    @Test
    fun insights() {
        capture("shell-insights-loading") { AuthenticatedShell(remember { container(tab = AppRouter.TabIdentifier.insights) }) }
    }

    /** The page of a metric inside its tab. Alone, its period bar has the whole lower edge; here it stands above the tabs, eight points as on the iPhone. */
    @Test
    fun bloodPressure() {
        val screen = capture("shell-blood-pressure", before = {
            val pill = hasTestTag("insights.tabStrip.pill.bloodPressure")
            waitUntil(20_000) { onAllNodes(pill).fetchSemanticsNodes().isNotEmpty() }
            onNode(pill).performClick()
            waitUntil(20_000) { onAllNodes(hasTestTag("insights.page.header.title.bloodPressure"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            // The rest is not found here, which this page and the overview beside it say each on their own.
            waitUntil(20_000) { waitForIdle(); onAllNodes(hasTestTag("hl.errorBanner")).fetchSemanticsNodes().size == 2 }
        }) { AuthenticatedShell(remember { container(tab = AppRouter.TabIdentifier.insights, httpClient = oneReading(), session = signedIn).also { runBlocking { it.authStore.bootstrap() } } }) }
        // At the largest text size a menu stands there instead.
        val period = screen.elements.singleOrNull { it.id == "hl.periodBar" }?.frame ?: return
        assertEquals(CaptureVariant.HEIGHT - TabBarMetrics.safeArea.value - 8.0, period.y + period.height, 0.5)
    }

    /** The pages of more than one metric stand between the metrics, in the same tab. */
    @Test
    fun insightsMood() = special(InsightsSpecialPage.mood)

    @Test
    fun insightsMedications() = special(InsightsSpecialPage.medications)

    @Test
    fun insightsEcg() = special(InsightsSpecialPage.ecg)

    private fun special(page: InsightsSpecialPage) {
        capture("shell-insights-${page.name}", before = {
            val pill = hasTestTag("insights.tabStrip.pill.${page.name}")
            // Each page comes with a read of its own, and one that comes late moves the others.
            for (each in listOf(InsightsSpecialPage.mood, InsightsSpecialPage.medications, InsightsSpecialPage.ecg)) {
                waitUntil(20_000) { waitForIdle(); onAllNodes(hasTestTag("insights.tabStrip.pill.${each.name}")).fetchSemanticsNodes().isNotEmpty() }
            }
            onNode(pill).performScrollTo().performClick()
            waitUntil(20_000) { waitForIdle(); onAllNodes(hasTestTag("insights.page.header.title.${page.name}"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            // The overview stands beside the first page and says what is not found here.
            if (page == InsightsSpecialPage.mood) waitUntil(20_000) { onAllNodes(hasTestTag("hl.errorBanner")).fetchSemanticsNodes().isNotEmpty() }
            waitForIdle()
        }) {
            AuthenticatedShell(remember {
                container(tab = AppRouter.TabIdentifier.insights, httpClient = answering(everyPage), session = signedIn).also {
                    runBlocking { it.authStore.bootstrap() }
                    it.moduleGate.apply(mapOf("mood" to true, "medications" to true))
                }
            })
        }
    }

    private val everyPage = mapOf(
        "/api/analytics" to """{"summaries":{}}""",
        "/api/mood-entries" to listOf("GUT", "SUPER_GUT", "OKAY", "GUT").withIndex().joinToString(",", """{"entries":[""", """],"meta":{"total":4,"limit":25,"offset":0}}""") { (index, mood) ->
            val day = "2026-11-${30 - index}"
            """{"id":"m$index","mood":"$mood","tags":[],"tagKeys":[],"moodLoggedAt":"${day}T07:30:00.000Z","source":"MANUAL","note":null,"ratedFactors":[]}"""
        },
        "/api/medications" to """[{"id":"lis","name":"Lisinopril","dose":"10 mg","active":true,"createdAt":"2026-03-02T08:00:00Z","notificationsEnabled":true,
            "schedules":[{"scheduleType":"SCHEDULED","rrule":"FREQ=DAILY","timesOfDay":["08:00"],"windowStart":"08:00"}]}]""",
        "/api/medications/intake" to "[]",
        "/api/medications/compliance" to "[]",
        "/api/insights/ecg" to """{"hasRecordings":true,"recordings":[{"id":"ecg-1","recordedAt":"2026-11-28T07:12:33.000Z","averageHeartRate":61,"classification":"NOT_DETECTED","durationSeconds":30,"hasWaveform":true,
            "lead":"I","sampleCount":1500,"samplingFrequency":50,"source":"APPLE_HEALTH"}]}""",
    )

    private fun answering(answers: Map<String, String>) = testClient().addInterceptor { chain ->
        val answer = answers[chain.request().url.encodedPath]
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (answer != null) 200 else 404).message("answer")
            .body((if (answer != null) """{"data":$answer,"error":null}""" else """{"data":null,"error":"not found"}""").toResponseBody("application/json".toMediaType())).build()
    }.build()

    /** Without a session the stores ask for nothing. */
    private val signedIn = mapOf(KeychainKey.deviceID to "device-1", KeychainKey.authToken to "bearer-1", KeychainKey.refreshToken to "refresh-1", KeychainKey.userID to "user-1")

    /** An account whose one kind of value is the blood pressure. */
    private fun oneReading() = testClient().addInterceptor { chain ->
        val isSummary = chain.request().url.encodedPath == "/api/analytics"
        val value = """{"count":3,"latest":128,"min":120,"max":130,"mean":126,"lastSeenAt":"2026-11-30T06:30:00.000Z"}"""
        val answer = if (isSummary) """{"data":{"summaries":{"BLOOD_PRESSURE_SYS":$value,"BLOOD_PRESSURE_DIA":$value}},"error":null}""" else """{"data":null,"error":"not found"}"""
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (isSummary) 200 else 404).message("answer")
            .body(answer.toResponseBody("application/json".toMediaType())).build()
    }.build()

    @Test
    fun capturePicker() {
        capture("capture-picker", before = { onNodeWithTag("plus.circle").performClick() }) { AuthenticatedShell(remember { container() }) }
    }

    @Test
    fun undo() {
        capture("shell-undo") { AuthenticatedShell(remember { container().apply { undoCoordinator.enqueue("Lisinopril 10 mg", ttl = 600.0) {} } }) }
    }

    @Test
    fun offline() {
        capture("shell-offline") {
            AuthenticatedShell(remember { container(online = false).apply { backendAvailability.start(reachability) } })
        }
    }

    /** The strip takes its room: the way back and the head of the page stand below it. iOS lays it over them. */
    @Test
    fun offlinePage() {
        val screen = capture("shell-offline-page", before = {
            onNodeWithTag("more.toolbar.gear").performClick()
            waitForIdle()
        }) {
            AuthenticatedShell(
                remember { container(online = false, tab = AppRouter.TabIdentifier.more).apply { backendAvailability.start(reachability) } },
            )
        }
        val offline = screen.elements.first { it.label == localized("Offline. Showing cached values.") }.frame
        val back = screen.elements.single { it.id == "BackButton" }.frame
        assertTrue("$offline, $back", back.y >= offline.y + offline.height - 0.5)
    }

    /** Doses that waited had been taken elsewhere. Alone, over the medications, and below the line that says there is no connection. */
    @Test
    fun alreadyTaken() {
        capture("shell-already-taken") { AuthenticatedShell(remember { container(tab = AppRouter.TabIdentifier.meds).also(::tellTwice) }) }
    }

    @Test
    fun alreadyTakenOffline() {
        val screen = capture("shell-already-taken-offline") {
            AuthenticatedShell(
                remember {
                    container(online = false, tab = AppRouter.TabIdentifier.meds).apply {
                        backendAvailability.start(reachability)
                        tellTwice(this)
                    }
                },
            )
        }
        val notice = screen.elements.single { it.id == "med.alreadyTaken.notice" }.frame
        val offline = screen.elements.first { it.label == localized("Offline. Showing cached values.") }.frame
        assertTrue("$offline, $notice", notice.y >= offline.y + offline.height - 0.5)
    }

    private fun tellTwice(container: AppContainer) = with(container.alreadyTakenNotice) {
        hold = 600.seconds
        show(MedicationAlreadyTaken(MOMENT.minusSeconds(660), source = "WEB"))
        show(MedicationAlreadyTaken(MOMENT.minusSeconds(60), source = "TELEGRAM"))
    }

    @Test
    fun lock() {
        val screen = capture("app-lock") { RootPrivacyShield(unavailabilityHint = null, onUnlock = {}, onSignOut = {}) }
        assertTrue(screen.elements.any { it.id == LockOverlay.unlockButtonIdentifier } && screen.elements.any { it.id == LockOverlay.signOutButtonIdentifier })
    }

    /** The lock of the phone was taken away: nobody can open the app, and it says why. */
    @Test
    fun lockWithoutScreenLock() {
        capture("app-lock-unavailable") {
            RootPrivacyShield(
                localizedString("Face ID, Touch ID or device passcode are unavailable on this device. Please enable them in the iPhone Settings or sign out here."),
                onUnlock = {}, onSignOut = {},
            )
        }
    }

    @Test
    fun loading() {
        capture("root-loading") { Box(Modifier.background(HLColor.background)) { LoadingScreen() } }
    }

    companion object {
        internal fun container(online: Boolean = true, tab: AppRouter.TabIdentifier = AppRouter.TabIdentifier.more, httpClient: OkHttpClient = OkHttpClient(), session: Map<String, String> = emptyMap()): AppContainer {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val keychain = InMemoryKeychain(mapOf(KeychainKey.serverURL to "https://health.example.org") + session)
            return AppContainer(
                environment = AppEnvironment.resolve(keychain),
                keychain = keychain,
                // The first sync is over, see SyncNoticesCapture for it.
                defaults = InMemoryUserDefaults(mapOf(FirstLoginSyncBanner.completedDefaultsKey to true)),
                networkPathMonitor = { it(NetworkPath(online)) },
                openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) },
                openCache = { SWRCache.makeInMemory(context) },
                webAuthenticationDriver = null,
                httpClient = httpClient,
            ).apply { appRouter.selectedTab = tab }
        }
    }
}
