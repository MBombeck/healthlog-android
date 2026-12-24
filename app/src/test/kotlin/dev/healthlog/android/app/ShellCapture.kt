package dev.healthlog.android.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.TabBarMetrics
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AppRouter
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.InMemoryUserDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bar, the picker behind it, and what lies over every page. */
class ShellCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private fun container(online: Boolean = true, tab: AppRouter.TabIdentifier = AppRouter.TabIdentifier.more): AppContainer {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keychain = InMemoryKeychain(mapOf(KeychainKey.serverURL to "https://health.example.org"))
        return AppContainer(
            environment = AppEnvironment.resolve(keychain),
            keychain = keychain,
            // The first sync is over, see SyncNoticesCapture for it.
            defaults = InMemoryUserDefaults(mapOf(FirstLoginSyncBanner.completedDefaultsKey to true)),
            networkPathMonitor = { it(online) },
            openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) },
            openCache = { SWRCache.makeInMemory(context) },
            webAuthenticationDriver = null,
        ).apply { appRouter.selectedTab = tab }
    }

    @Test
    fun more() {
        val screen = capture("shell-more") { AuthenticatedShell(remember { container() }) }
        val tabs = screen.elements.filter { it.id in listOf("house", "pills", "plus.circle", "sparkles", "ellipsis") }
        assertEquals(listOf("house", "pills", "plus.circle", "sparkles", "ellipsis"), tabs.sortedBy { it.frame.x }.map { it.id })
        assertTrue("$tabs", tabs.all { it.frame.width >= 48 && it.frame.height >= 48 })
    }

    @Test
    fun home() {
        capture("shell-home") { AuthenticatedShell(remember { container(tab = AppRouter.TabIdentifier.home) }) }
    }

    @Test
    fun medications() {
        capture("shell-medications") { AuthenticatedShell(remember { container(tab = AppRouter.TabIdentifier.meds) }) }
    }

    @Test
    fun insights() {
        capture("shell-insights") { AuthenticatedShell(remember { container(tab = AppRouter.TabIdentifier.insights) }) }
    }

    /** The page of a metric inside its tab. Alone, its period bar has the whole lower edge; here it stands above the tabs, eight points as on the iPhone. */
    @Test
    fun bloodPressure() {
        val screen = capture("shell-blood-pressure", before = {
            onNodeWithTag("insights.bloodPressure").performClick()
            waitForIdle()
        }) { AuthenticatedShell(remember { container(tab = AppRouter.TabIdentifier.insights) }) }
        // At the largest text size a menu stands there instead.
        val period = screen.elements.singleOrNull { it.id == "hl.periodBar" }?.frame ?: return
        assertEquals(CaptureVariant.HEIGHT - TabBarMetrics.safeArea.value - 8.0, period.y + period.height, 0.5)
    }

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
}
