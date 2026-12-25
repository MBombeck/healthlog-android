package dev.healthlog.android.app

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AppRouter
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.CapturedScreen
import dev.healthlog.android.testing.capture.HermeticWorld
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.url
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The walk of `QASweepScreenshotsTest`, the screenshot sweep of iOS: the whole
 * app in the world of its UI tests, each capture under the name it has there.
 * These are the ones port/treediff.py lays beside the iPhone. For a new page:
 * its line here, then `port/reference.py import` once more, which brings the
 * answers the iPhone got for the captures named here.
 */
class SweepCapture(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private lateinit var world: HermeticWorld

    private val container: AppContainer by lazy {
        val defaults = InMemoryUserDefaults()
        UserDefaults.standard = defaults
        val server = "https://uitest.hermetic.local"
        AppContainer(
            environment = AppEnvironment(baseURL = checkNotNull(url(server)), bundleID = "dev.healthlog.app", appVersion = "1.7.0", buildNumber = "1"),
            keychain = InMemoryKeychain(
                mapOf(
                    KeychainKey.serverURL to server,
                    KeychainKey.deviceID to "device-1",
                    KeychainKey.authToken to "bearer-1",
                    KeychainKey.refreshToken to "refresh-1",
                    KeychainKey.userID to "hermetic-user",
                ),
            ),
            defaults = defaults,
            networkPathMonitor = { it(NetworkPath(true)) },
            openOutboxStore = { OutboxStore.makeInMemory(ApplicationProvider.getApplicationContext(), PlainOutboxPayloads()) },
            openCache = { SWRCache.makeInMemory(ApplicationProvider.getApplicationContext()) },
            webAuthenticationDriver = null,
            httpClient = world.client,
        ).also { runBlocking { it.authStore.bootstrap() } }
    }

    private fun sweep(name: String, tab: AppRouter.TabIdentifier, before: ComposeContentTestRule.() -> Unit): CapturedScreen {
        assumeTrue("the answers of the server for $name are not written yet, see HermeticWorld", HermeticWorld.isThere(name, variant))
        world = HermeticWorld(name, variant)
        HLClock.hold(world.moment, world.zone)
        container.appRouter.selectedTab = tab
        return capture(name, world.moment, world.zone, before = {
            before()
            until { world.isQuiet() }
            waitForIdle()
        }) { AuthenticatedShell(container) }.also { world.report() }
    }

    private fun ComposeContentTestRule.until(condition: () -> Boolean) = waitUntil(TIMEOUT) {
        waitForIdle()
        condition()
    }

    private fun ComposeContentTestRule.tap(tag: String) {
        until { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        val inScroll = hasTestTag(tag) and hasAnyAncestor(hasScrollAction())
        if (onAllNodes(inScroll).fetchSemanticsNodes().isNotEmpty()) onNodeWithTag(tag).performScrollTo()
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    private fun ComposeContentTestRule.medicationsAreThere() = until { container.medicationsStore.medications.isNotEmpty() && world.isQuiet() }

    @Test
    fun medications() {
        sweep("00-meds-top", AppRouter.TabIdentifier.meds) { medicationsAreThere() }
    }

    @Test
    fun more() {
        sweep("00-more-top", AppRouter.TabIdentifier.more) {}
    }

    @Test
    fun logSheet() {
        sweep("01-log-sheet-top", AppRouter.TabIdentifier.more) { tap("plus.circle") }
    }

    @Test
    fun medicationDetail() {
        sweep("02-meds-detail-top", AppRouter.TabIdentifier.meds) {
            medicationsAreThere()
            tap("medications.card.mkshot-med-trulicity")
        }
    }

    @Test
    fun medicationAdd() {
        sweep("02-meds-add-top", AppRouter.TabIdentifier.meds) {
            medicationsAreThere()
            tap("medications.header.addButton")
        }
    }

    @Test
    fun bloodPressure() {
        sweep("04-metric-blood-pressure-top", AppRouter.TabIdentifier.insights) { tap("insights.tabStrip.pill.bloodPressure") }
    }

    @Test
    fun settings() {
        sweep("06-settings-hub-top", AppRouter.TabIdentifier.more) { tap("more.toolbar.gear") }
    }

    @Test
    fun settingsAccount() {
        sweep("06-settings-account-top", AppRouter.TabIdentifier.more) {
            tap("more.toolbar.gear")
            tap("settings.hub.account")
        }
    }

    @Test
    fun settingsAbout() {
        sweep("06-settings-about-top", AppRouter.TabIdentifier.more) {
            tap("more.toolbar.gear")
            tap("settings.hub.about")
        }
    }

    private companion object {
        const val TIMEOUT = 20_000L
    }
}
