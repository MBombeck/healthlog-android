package dev.healthlog.android.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.app.FirstLoginSyncBanner.Phase
import dev.healthlog.android.app.FirstLoginSyncBanner.Reading
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.components.HealthKitConnectBanner
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLGlassScope
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.hlGlassSource
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.HealthSync
import dev.healthlog.android.services.HealthSyncProgress
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The first sync with what is left of it, and what the start page says when the health data stops. */
class SyncNoticesCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private val importing = HealthSyncProgress(isConnected = true, isRunning = true, isFirstImport = true, done = 7, total = 19)

    @Test
    fun firstImport() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keychain = InMemoryKeychain()
        val container = AppContainer(
            environment = AppEnvironment.resolve(keychain), keychain = keychain, defaults = InMemoryUserDefaults(), networkPathMonitor = { it(NetworkPath(true)) },
            openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) }, openCache = { SWRCache.makeInMemory(context) }, webAuthenticationDriver = null,
        )
        val screen = capture("first-sync-banner", before = {
            waitUntil(10_000) { onAllNodesWithTag("sync.firstLogin.banner").fetchSemanticsNodes().isNotEmpty() }
        }) {
            HLGlassScope {
                Box(Modifier.fillMaxSize().background(HLColor.background).hlGlassSource())
                Box(Modifier.fillMaxSize(), Alignment.BottomCenter) { FirstLoginSyncBanner(container.syncStateStore, container.overview.dashboardStore, importing, remember { InMemoryUserDefaults() }) }
            }
        }
        assertTrue("twelve kinds of values are still out", screen.texts.any { "12" in it.text })
    }

    @Test
    fun problems() {
        capture("health-sync-problems") {
            HLPage { for (problem in HealthSyncProgress.Problem.entries) HealthSyncProblemCard(problem, isWorking = false, onConnect = {}) }
        }
    }

    /** Connecting came to nothing: the card says so, or the wheel would stop without a word. */
    @Test
    fun problemStays() {
        val screen = capture("health-sync-problem-failed") {
            HLPage {
                HealthSyncProblemCard(HealthSyncProgress.Problem.disconnected, isWorking = false, hasFailed = true, onConnect = {})
                HealthSyncProblemCard(HealthSyncProgress.Problem.disconnected, isWorking = true, onConnect = {})
            }
        }
        assertTrue(screen.elements.any { it.id == "home.healthSync.failed" })
    }

    @Test
    fun obstacles() {
        capture("health-sync-obstacles") {
            HLPage { for (obstacle in HealthSync.Obstacle.entries) HealthSyncObstacleCard(obstacle, onFix = {}, onLater = {}) }
        }
    }

    @Test
    fun connectBanner() {
        val screen = capture("health-connect-banner") {
            HLPage {
                HealthKitConnectBanner(isShown = true, isRequesting = false, isDeclined = false, hasFailed = false, onConnect = {}, onDismiss = {})
                HealthKitConnectBanner(isShown = true, isRequesting = true, isDeclined = false, hasFailed = false, onConnect = {}, onDismiss = {})
                HealthKitConnectBanner(isShown = true, isRequesting = false, isDeclined = true, hasFailed = true, onConnect = {}, onDismiss = {})
                HealthKitConnectBanner(isShown = true, isRequesting = false, isDeclined = false, hasFailed = true, onConnect = {}, onDismiss = {})
            }
        }
        val texts = screen.texts.map { it.text }
        assertEquals("after a no the button names the way that is left", 1, texts.count { it == localized("Open settings") })
        assertEquals(3, texts.count { it == localized("Connect") })
        assertTrue(localized("You declined Apple Health. Tap to allow it in iPhone Settings.") in texts && localized("onboarding.permission.healthKit.failed") in texts)
    }

    /** The check mark of the end. It goes after a second and a half, so it is drawn alone. */
    @Test
    fun firstSyncIsThrough() {
        capture("first-sync-done") {
            HLGlassScope {
                Box(Modifier.fillMaxSize().background(HLColor.background).hlGlassSource())
                Box(Modifier.fillMaxSize(), Alignment.BottomCenter) { Phase.done.Banner(first) }
            }
        }
    }

    // MARK: - When the banner shows

    private val first = Reading(hasCompletedFirstSync = false, hasHandshake = false, isLoading = true, pendingSyncCount = 0, health = HealthSyncProgress())

    @Test
    fun `the banner shows once per install, and as long as the history of the phone comes in`() {
        assertEquals(Phase.visible, FirstLoginSyncBanner.afterGrace(wasOpen = true, now = first))
        assertEquals("so fast that only the check mark is seen", Phase.done, FirstLoginSyncBanner.afterGrace(wasOpen = true, now = first.copy(hasHandshake = true)))
        assertEquals("a warm start shows nothing", Phase.finished, FirstLoginSyncBanner.afterGrace(wasOpen = false, now = first.copy(hasCompletedFirstSync = true)))
        assertEquals(Phase.done, FirstLoginSyncBanner.afterChange(Phase.visible, first.copy(hasHandshake = true)))

        val later = first.copy(hasCompletedFirstSync = true, hasHandshake = true, health = importing)
        assertTrue(later.windowOpen)
        assertEquals(Phase.visible, FirstLoginSyncBanner.afterChange(Phase.finished, later))
        // The import pauses: nothing says that it is through.
        val paused = later.copy(health = importing.copy(isRunning = false))
        assertFalse(paused.windowOpen)
        assertEquals(Phase.finished, FirstLoginSyncBanner.afterChange(Phase.visible, paused))
        assertEquals(Phase.done, FirstLoginSyncBanner.afterChange(Phase.visible, later.copy(health = importing.copy(isFirstImport = false))))
    }
}
