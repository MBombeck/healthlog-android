package dev.healthlog.android.screens.medications

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.HLEnvironment
import dev.healthlog.android.designsystem.HLSheetBar
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.stores.MedicationDetailRoute
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The minimum of the person, and a medication nobody weighs. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenCapture.SDK], qualifiers = "w402dp-h874dp-xhdpi")
class MedicationSupplyFlowTest {
    private val compose = createAndroidComposeRule(ComponentActivity::class.java)

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MedicationsFlowTest.EmptyActivity()).around(compose)
    private val world by lazy { MedicationsWorld(MedicationsWorld.Mode.supply) }

    @Before
    fun holdTheClock() {
        Locale.setDefault(Locale.US)
        TimeZone.setDefault(TimeZone.getTimeZone(ScreenCapture.ZONE))
        LocaleFormats.current = IcuFormats
        Localized.catalogue = ResourceCatalogue { ApplicationProvider.getApplicationContext<Application>().resources }
        HLClock.hold(ScreenCapture.MOMENT, ScreenCapture.ZONE)
    }

    @After
    fun release() = HLClock.release()

    private fun openPage(id: String, vararg keys: ServerFeatureKey = arrayOf(ServerFeatureKey.minimumStock, ServerFeatureKey.topical)) {
        world.container
        ServerFeatureKeys.record(keys.map { it.rawValue })
        compose.setContent { HLEnvironment { MedicationsTab(world.container) } }
        compose.waitFor { world.container.medicationsStore.hasLoadedMedications && !world.container.medicationsStore.isLoading }
        compose.runOnIdle { world.container.appRouter.openMedicationDetail(MedicationDetailRoute(id, MedicationDetailRoute.Focus.overview)) }
        compose.waitForTag("medications.detail.inventory")
        compose.waitForIdle()
    }

    private fun shows(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun tap(tag: String) {
        compose.waitForTag(tag)
        compose.settle()
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        compose.waitForIdle()
    }
    private fun field(tag: String) = compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(tag)))
    private fun writes() = world.asked.filter { it.method != "GET" }

    @Test
    fun `the notice stands until the supply is filled up, without the page being opened again`() {
        openPage("lis")
        assertTrue(shows("medications.detail.inventory.belowMinimum"))
        tap("medications.detail.inventory.register")
        compose.waitForTag("med.inventory.editor.units")
        field("med.inventory.editor.units").performTextInput("30")
        compose.onNodeWithTag(HLSheetBar.confirmIdentifier).performClick()
        compose.waitFor { !shows("medications.detail.inventory.belowMinimum") }
        assertEquals(39, world.container.medicationsStore.medications.single { it.id == "lis" }.stockDosesRemaining)
    }

    @Test
    fun `the minimum is changed, and an empty field takes it away`() {
        openPage("lis")
        tap("medications.detail.inventory.minimum")
        field("med.inventory.minimum.doses").performTextClearance()
        field("med.inventory.minimum.doses").performTextInput("5")
        compose.onNodeWithTag(HLSheetBar.confirmIdentifier).performClick()
        compose.waitFor { !shows("med.inventory.minimum.doses") && !shows("medications.detail.inventory.belowMinimum") }
        assertEquals("""{"minimumStockDoses":5}""", writes().single().body)
        tap("medications.detail.inventory.minimum")
        field("med.inventory.minimum.doses").performTextClearance()
        compose.onNodeWithTag(HLSheetBar.confirmIdentifier).performClick()
        compose.waitFor { compose.onAllNodesWithTag("medications.detail.inventory.minimum").fetchSemanticsNodes().isNotEmpty() && writes().size == 2 }
        assertEquals("""{"minimumStockDoses":null}""", writes().last().body)
        compose.waitFor { compose.onAllNodes(hasText("No minimum stock set")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `a server without the key offers no minimum`() {
        openPage("lis", ServerFeatureKey.topical)
        assertFalse(shows("medications.detail.inventory.minimum"))
    }

    @Test
    fun `a cream has packs and no numbers`() {
        openPage("cre")
        val card = compose.onNodeWithTag("medications.detail.inventory", useUnmergedTree = true)
        card.performScrollTo()
        assertTrue(compose.onAllNodes(hasText("—", substring = true)).fetchSemanticsNodes().isEmpty())
        assertFalse(shows("medications.detail.inventory.minimum"))
        assertFalse(shows("medications.detail.inventory.belowMinimum"))
        tap("medications.detail.inventory.register")
        compose.waitForTag("med.inventory.editor.type")
        assertFalse(shows("med.inventory.editor.units"))
        compose.onNodeWithTag(HLSheetBar.confirmIdentifier).assertIsEnabled().performClick()
        compose.waitFor { writes().isNotEmpty() }
        assertFalse(writes().single().body, "unitsTotal" in writes().single().body)
    }

    @Test
    fun `a pack called used up by mistake is put back`() {
        openPage("cre")
        tap("medications.detail.inventory.item.tube-2")
        compose.waitForTag("med.inventory.editor.notusedup")
        assertFalse(shows("med.inventory.editor.usedup"))
        tap("med.inventory.editor.notusedup")
        compose.waitFor { compose.onAllNodes(hasText("Used up")).fetchSemanticsNodes().isEmpty() && !shows("med.inventory.editor.notusedup") }
        assertTrue(writes().single().body, Regex(""""unitsRemaining":1(\.0)?}""").containsMatchIn(writes().single().body))
        tap("medications.detail.inventory.item.tube-2")
        compose.waitForTag("med.inventory.editor.usedup")
    }

    @Test
    fun `where it is counted a pack without a number is not saved`() {
        openPage("lis")
        tap("medications.detail.inventory.register")
        compose.waitForTag("med.inventory.editor.units")
        compose.onNodeWithTag(HLSheetBar.confirmIdentifier).assertIsNotEnabled()
    }

    @Test
    fun `on the skin is offered where the server takes it, and stays where it is stored`() {
        val topical = MedicationDeliveryFormOption.topical
        assertFalse(topical in MedicationDeliveryFormOption.offered(MedicationDeliveryFormOption.oral, takesTopical = false))
        assertTrue(topical in MedicationDeliveryFormOption.offered(MedicationDeliveryFormOption.oral, takesTopical = true))
        assertTrue(topical in MedicationDeliveryFormOption.offered(topical, takesTopical = false))
        assertEquals(topical, MedicationDeliveryFormOption.from("TOPICAL"))
        assertEquals("TOPICAL", topical.wireValue)
    }
}
