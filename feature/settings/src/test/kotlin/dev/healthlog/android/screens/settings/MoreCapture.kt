package dev.healthlog.android.screens.settings

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.medicalsources.MedicalSourceCatalog
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.screens.settings.sub.MedicalSourcesGroup
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MeasurementsRoute
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.WellbeingRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.Bundle
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.Localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The More tab and the pages behind it, and where each row leads. */
class MoreCapture(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private val opened get() = openedAddresses

    private fun container(vararg path: Any): AppContainer {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keychain = InMemoryKeychain(mapOf(KeychainKey.serverURL to "https://health.example.org"))
        Bundle.main = SettingsWorld.shippedBuild
        return AppContainer(
            environment = AppEnvironment.resolve(keychain),
            keychain = keychain,
            defaults = InMemoryUserDefaults(),
            networkPathMonitor = { it(NetworkPath(false)) },
            openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) },
            openCache = { SWRCache.makeInMemory(context) },
            webAuthenticationDriver = null,
        ).apply { appRouter.morePath.addAll(path) }
    }

    @Composable
    private fun More(container: AppContainer) = NavigationStack(
        container.appRouter.morePath,
        root = { MoreScreen(container) },
        // The pages of the health record, of the wellbeing and the timeline are in modules of their own; the shell knows them.
        destination = { if (it in elsewhere) HLNavigationPage(onBack = { container.appRouter.morePath.pop() }, title = "$it") {} else HlMoreDestinations(it, container) },
    )

    /** The rows that open a page of the app, by their identifier. */
    private val pushes = mapOf(
        MoreScreen.Layout.aboutMeRow.id to MoreRoute.aboutMe, MoreScreen.Layout.illnessRow.id to MoreRoute.illness,
        MoreScreen.Layout.vaccinationsRow.id to MoreRoute.vaccinations, MoreScreen.Layout.environmentRow.id to MoreRoute.environment,
        MoreScreen.Layout.cycleRow.id to WellbeingRoute.cycle, MoreScreen.Layout.mentalWellbeingRow.id to WellbeingRoute.mentalWellbeing,
        MoreScreen.Layout.measurementsRow.id to MeasurementsRoute.picker,
        MoreScreen.Layout.timelineRow.id to MoreRoute.timeline,
        MoreScreen.Layout.visitsRow.id to MoreRoute.visits, MoreScreen.Layout.documentsRow.id to MoreRoute.documents,
        MoreScreen.Layout.labsRow.id to MoreRoute.labs, MoreScreen.Layout.imagingRow.id to MoreRoute.imaging,
        MoreScreen.Layout.vorsorgeRow.id to SettingsRoute.checkups,
        MoreScreen.Layout.nutritionRow.id to MoreRoute.nutrients,
        MoreScreen.Layout.personalRecordsRow.id to MoreRoute.personalRecords, MoreScreen.Layout.achievementsRow.id to MoreRoute.achievements,
        MoreScreen.Layout.workoutsRow.id to MoreRoute.workouts,
    )
    private val elsewhere: Set<Any> = pushes.values.toSet() + MoreRoute.search + MoreRoute.shareWithDoctor

    @Test
    fun more() {
        val screen = capture("more") { More(remember { container() }) }
        assertTrue(screen.elements.any { it.id == MoreScreen.Layout.gearToolbarAccessibilityIdentifier })
    }

    @Test
    fun moreEnd() {
        capture("more-end", before = { onNodeWithTag(MoreScreen.Layout.measurementsRow.accessibilityIdentifier).performScrollTo() }) { More(remember { container() }) }
    }

    @Test
    fun settings() {
        capture("settings") { More(remember { container(SettingsRoute.root) }) }
    }

    @Test
    fun account() {
        capture("settings-account") { More(remember { container(SettingsRoute.root, SettingsRoute.account) }) }
    }

    @Test
    fun signOutAsksFirst() {
        val screen = capture("settings-account-sign-out", before = { onNodeWithTag(MoreScreen.Layout.signOutRow.accessibilityIdentifier).performClick() }) {
            More(remember { container(SettingsRoute.root, SettingsRoute.account) })
        }
        assertTrue(screen.elements.any { it.id == "logout.confirm.signOut" })
    }

    @Test
    fun about() {
        capture("settings-about") { More(remember { container(SettingsRoute.root, SettingsRoute.about) }) }
    }

    @Test
    fun medicalSources() {
        capture("medical-sources", before = { onNodeWithTag("sources.hub.method.sources.method.healthScore").performClick() }) {
            More(remember { container(MoreRoute.medicalSources) })
        }
    }

    @Test
    fun `every row of the list leads somewhere`() {
        assumeTrue(variant == CaptureVariant.englishDark)
        val container = container().apply { moduleGate.apply(mapOf("cycle" to true)) }
        capture("more-rows", before = {
            for (row in MoreScreen.Layout.clinicalRows + MoreScreen.Layout.recordsRows) {
                // These two stand only where the server names them.
                if (row == MoreScreen.Layout.seizuresRow || row == MoreScreen.Layout.imagingRow || row == MoreScreen.Layout.medicalSourcesRow) continue
                val before = opened.size
                onNodeWithTag(row.accessibilityIdentifier).performScrollTo().performClick()
                waitForIdle()
                val page = pushes[row.id]
                assertEquals(row.id, before + if (page == null) 1 else 0, opened.size)
                if (page != null) {
                    assertEquals(row.id, listOf<Any>(page), container.appRouter.morePath.toList())
                    onNodeWithTag("BackButton").performClick()
                    waitForIdle()
                }
            }
            onNodeWithTag(MoreScreen.Layout.gearToolbarAccessibilityIdentifier).performScrollTo().performClick()
            waitForIdle()
            assertEquals(listOf<Any>(SettingsRoute.root), container.appRouter.morePath.toList())
            for (row in HubRow.entries.filter { it.destination is HubRow.Destination.Web }) {
                val before = opened.size
                onNodeWithTag(row.accessibilityIdentifier).performScrollTo().performClick()
                waitForIdle()
                assertEquals(row.id, before + 1, opened.size)
            }
            onNodeWithTag(HubRow.account.accessibilityIdentifier).performScrollTo().performClick()
            waitForIdle()
            onNodeWithTag("BackButton").performClick()
            waitForIdle()
            assertEquals(listOf<Any>(SettingsRoute.root), container.appRouter.morePath.toList())
        }) { More(container) }
        assertTrue("$opened", opened.all { it.startsWith("https://health.example.org/") })
    }

    @Test
    fun `every row has its words in the catalogue, and every source its group`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keys = MoreScreen.Layout.renderedRows.flatMap { listOfNotNull(it.title, it.subtitle) } + HubRow.entries.flatMap { listOf(it.title, it.subtitle) }
        @Suppress("DiscouragedApi")
        val missing = keys.filter { context.resources.getIdentifier(Localized.resourceName(it), "string", context.packageName) == 0 }
        assertEquals(emptyList<String>(), missing)
        assertEquals(MedicalSourceCatalog.all.size, MedicalSourcesGroup.entries.sumOf { group -> MedicalSourceCatalog.all.count { group.contains(it.id) } })
        assertTrue(MoreScreen.isTimelineAvailable(serverVersion = null) && !MoreScreen.isTimelineAvailable(serverVersion = "1.41.9"))
        assertTrue(MoreScreen.isImagingAvailable(null, "records.imaging") && !MoreScreen.isImagingAvailable(mapOf("imaging" to false), "records.imaging"))
    }
}
