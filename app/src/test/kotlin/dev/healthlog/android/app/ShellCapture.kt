package dev.healthlog.android.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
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
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AppRouter
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.localized
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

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
            networkPathMonitor = { it(NetworkPath(online)) },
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

    /** A letter shared from another app: the vault opens over whatever stood there, and nothing goes out before a yes. */
    @Test
    fun sharedFile() {
        val container = container(tab = AppRouter.TabIdentifier.home)
        val intake = DocumentIntake(container, ApplicationProvider.getApplicationContext<Context>())
        val letter = Uri.parse("content://other.app/Arztbrief.pdf")
        shadowOf(ApplicationProvider.getApplicationContext<Context>().contentResolver).registerInputStreamSupplier(letter) { "%PDF-1.4".byteInputStream() }
        intake.sharedArrived(listOf(letter))
        capture("shell-shared-file", before = {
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
}
