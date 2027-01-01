package dev.healthlog.android.screens.dashboard

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.HLEnvironment
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.screens.HomeStack
import dev.healthlog.android.screens.HomeWorld
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import java.util.Locale
import java.util.TimeZone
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

/** A dose taken from the start page that the server refuses stays open, and the page says so. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenCapture.SDK], qualifiers = "w402dp-h874dp-xhdpi")
class RefusedDoseTest {
    private val compose = createAndroidComposeRule(ComponentActivity::class.java)

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(EmptyActivity()).around(compose)
    private val world by lazy { HomeWorld(HomeWorld.Mode.morning) }
    private val store get() = world.container.medicationsStore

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

    private fun open(content: @Composable () -> Unit) {
        world
        MedicationCapabilities.record(MedicationCapability.entries.toSet(), UserDefaults.standard)
        compose.setContent { HLEnvironment { content() } }
    }

    private fun tags(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()

    private fun assertToldAndOpen() {
        compose.waitFor { world.asked.any { it.method != "GET" && it.path.startsWith("/api/medications") } }
        runCatching { compose.waitFor { tags("hl.errorBanner").isNotEmpty() } }
        compose.settle()
        assertTrue("refused, and nothing says so", tags("hl.errorBanner").isNotEmpty())
        assertEquals(IntakeStatus.pending, store.todayIntakes.first { it.id == "t-nap-1" }.status)
    }

    @Test
    fun `in the sheet of the day`() {
        open {
            LaunchedEffect(Unit) { store.load() }
            Sheet(true, {}) { AnstehendeEinnahmenSheet(store) }
        }
        compose.waitFor { tags("dashboard.intakesSheet.action.t-nap-1").isNotEmpty() }
        compose.settle()
        world.writeStatus = 422
        compose.onNodeWithTag("dashboard.intakesSheet.action.t-nap-1", useUnmergedTree = true).performClick()
        assertToldAndOpen()
    }

    /** Nine hours ahead it would be an extra dose. The card of the medication asks first, and so does this list. */
    @Test
    fun `a dose hours ahead opens the form and records nothing`() {
        var asked: MedicationIntake? = null
        open {
            LaunchedEffect(Unit) { store.load() }
            Sheet(true, {}) { AnstehendeEinnahmenSheet(store, DashboardDoors(intakeForm = { asked = it })) }
        }
        compose.waitFor { tags("dashboard.intakesSheet.action.t-nap-2").isNotEmpty() }
        compose.settle()
        compose.onNodeWithTag("dashboard.intakesSheet.action.t-nap-2", useUnmergedTree = true).performClick()
        compose.settle()
        assertEquals("t-nap-2", asked?.id)
        assertTrue(world.asked.none { it.method != "GET" && it.path.startsWith("/api/medications") })
    }

    @Test
    fun `on the line of the to-do card`() {
        open { HomeStack(world.container) }
        val taken = SemanticsMatcher("offers Taken") { node ->
            node.config.getOrElseNullable(SemanticsActions.CustomActions) { null }.orEmpty().any { it.label == localized("Taken") }
        }
        compose.waitFor { compose.onAllNodes(taken).fetchSemanticsNodes().isNotEmpty() }
        compose.settle()
        world.writeStatus = 422
        val action = compose.onAllNodes(taken)[0].fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == localized("Taken") }
        compose.runOnIdle { action.action() }
        assertToldAndOpen()
    }

    /** So the module needs no test manifest. */
    private class EmptyActivity : ExternalResource() {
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
