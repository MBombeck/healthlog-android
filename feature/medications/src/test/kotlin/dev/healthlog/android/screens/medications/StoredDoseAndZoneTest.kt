package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.models.MedicationIngredient
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.ServerFeatureMirror
import dev.healthlog.android.models.ServerFeatures
import dev.healthlog.android.screens.glp1.SideEffectChoices
import dev.healthlog.android.screens.glp1.SideEffectKind
import dev.healthlog.android.screens.glp1.SideEffectLogSheet
import dev.healthlog.android.screens.glp1.SideEffectsLogbookSection
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MedicationDetailRoute
import dev.healthlog.android.stores.injectionSitePrefsStore
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** What the server stores in its own words and its own time, and what a person reads: the unit in their language, the clock of their profile. */
class StoredDoseAndZoneTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private var world: MedicationsWorld? = null
    private val zones = ProfileTimeZoneBox.shared

    @After
    fun letGo() {
        world?.close()
        ServerFeatureMirror.shared.store(null)
        ProfileTimeZoneBox.shared = zones
    }

    private fun open(mode: MedicationsWorld.Mode = MedicationsWorld.Mode.filled): AppContainer {
        val opened = MedicationsWorld(mode, storedDose = "2 tablets").also { world = it }
        ServerFeatureMirror.shared.store(ServerFeatures(trackIntake = true))
        ServerFeatureKeys.record(ServerFeatureKey.entries.map { it.rawValue })
        return opened.container
    }

    private fun ComposeContentTestRule.waitForTag(tag: String) =
        waitUntil(10_000) { onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    /** Everything that is written and everything that is said, over all windows. */
    private fun ComposeContentTestRule.words(): List<String> {
        fun words(node: SemanticsNode): List<String> = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + listOfNotNull(node.config.getOrNull(SemanticsProperties.StateDescription)) +
            listOfNotNull(node.config.getOrNull(SemanticsActions.OnClick)?.label) +
            node.config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label } + node.children.flatMap(::words)
        return onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().flatMap(::words)
    }

    /** The unit of a stored dose, worded at least [times] times and never raw. */
    private fun ComposeContentTestRule.wordsTheDose(times: Int = 1) {
        val words = words()
        assertEquals(emptyList<String>(), words.filter { "tablets" in it })
        assertTrue("$words", words.count { "2\u00A0Tabletten" in it } >= times)
    }

    private fun counted(content: @Composable (AppContainer) -> Unit = {}, steps: ComposeContentTestRule.(AppContainer) -> Unit) {
        assumeTrue(variant == CaptureVariant.germanLight)
        val container = open()
        drive({
            MedicationsTab(container)
            if (container.medicationsStore.hasLoadedMedications) content(container)
        }) {
            waitFor { container.medicationsStore.hasLoadedMedications && !container.medicationsStore.isLoading }
            steps(container)
        }
    }

    @Test
    fun `the list, the hidden and the archived ones`() = counted { container ->
        runOnIdle { container.medicationVisibilityStore.hide("hid") }
        waitForIdle()
        wordsTheDose(times = 4)
        val expand = localized("medications.section.list.expand")
        while (onAllNodes(hasText(expand) or hasContentDescription(expand)).fetchSemanticsNodes().isNotEmpty()) {
            onAllNodes(hasText(expand) or hasContentDescription(expand)).onFirst().performScrollTo().performClick()
            waitForIdle()
        }
        assertTrue("both are on the page", words().any { "Magnesium" in it } && words().any { "Amoxicillin" in it })
        wordsTheDose(times = 6)
    }

    @Test
    fun `the page of a medication`() = counted { container ->
        runOnIdle { container.appRouter.openMedicationDetail(MedicationDetailRoute("lis", MedicationDetailRoute.Focus.overview)) }
        waitForTag("med.courses.advanced")
        wordsTheDose()
    }

    @Test
    fun `the chooser of a dose, and the card that asks once more`() = counted({ container ->
        Sheet(true, {}) { MedicationQuickIntakeSheet(container.medicationsStore, container.injectionSitePrefsStore, onDismiss = {}) }
    }) {
        waitForTag("meds.quick.chooser.row.nap")
        // Naproxen, the injection, the evening dose and the one as needed.
        wordsTheDose(times = 4)
        onAllNodesWithTag("meds.quick.chooser.row.nap").onFirst().performScrollTo().performClick()
        waitForTag("meds.quick.commit")
        wordsTheDose()
    }

    @Test
    fun `the place of an injection`() = counted({ container ->
        Sheet(true, {}) {
            container.medicationsStore.medications.firstOrNull { it.id == "tru" }?.let { IntakeSiteCaptureSheet(container.medicationsStore, container.injectionSitePrefsStore, it) {} }
                ?: HLSheetScaffold("") {}
        }
    }) {
        waitForTag("meds.quick.site.skip")
        wordsTheDose()
    }

    @Test
    fun `the order of the cards`() = counted({ container ->
        Sheet(true, {}) { MedicationsLayoutCustomizeSheet(container.medicationsStore, container.medicationVisibilityStore) }
    }) { wordsTheDose() }

    /** A server in Berlin's clock, a phone in Berlin, a profile in New York. */
    private fun inNewYork(body: () -> Unit) {
        ProfileTimeZoneBox.shared = ProfileTimeZoneBox(InMemoryUserDefaults()).apply { update(ZoneId.of("America/New_York")) }
        body()
    }

    @Test
    fun `a side effect is entered in the zone of the profile, and the form says so`() = inNewYork {
        val texts = capture("side-effect-other-zone") {
            Sheet(true, {}) { SideEffectLogSheet(SideEffectChoices.offered(null, builtIn = SideEffectKind.Category.entries, featureKeys = null)) { _, _, _, _ -> null } }
        }.texts.map { it.text }
        if (variant == CaptureVariant.germanLight) assertTrue("$texts", "04:41" in texts && "New York, 04:41" in texts)
        assertTrue("the clock of the phone stands nowhere: $texts", texts.none { "10:41" in it })
    }

    @Test
    fun `the logbook counts its days in the zone of the profile`() = inNewYork {
        assumeTrue(variant == CaptureVariant.germanLight)
        drive({}) {
            // Half past four in the morning in Berlin is still the evening before in New York.
            assertEquals(localized("Yesterday"), SideEffectsLogbookSection.dayLabel(Instant.parse("2026-11-30T03:30:00Z")))
            assertEquals(localized("Today"), SideEffectsLogbookSection.dayLabel(Instant.parse("2026-11-30T05:30:00Z")))
            assertEquals("28. Nov. 2026", SideEffectsLogbookSection.dayLabel(Instant.parse("2026-11-29T04:30:00Z")))
        }
    }

    @Test
    fun `the allowed units of an ingredient are a choice`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val container = open(MedicationsWorld.Mode.journals)
        val line = MedicationIngredient(nutrient = "vitamin_d", amountPerUnit = 25.0, unit = "spoon")
        val model = MedicationCompositionEditorModel("vit", listOf(line), container.medicationIngredientsRepo)
        drive({
            LaunchedEffect(model) {
                model.loadCatalog()
                model.markUnitMismatches()
            }
            model.catalog?.let { catalog -> for (row in model.rows) MedicationCompositionRowEditor(model, row, catalog) }
        }) {
            val said = "Für diesen Nährstoff gehen nur µg oder IE."
            waitUntil(10_000) { model.rows.single().allowedUnits != null }
            waitForIdle()
            assertTrue("${words()}", said in words())
        }
    }
}
