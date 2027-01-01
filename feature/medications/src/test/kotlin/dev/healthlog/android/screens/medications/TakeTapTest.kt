package dev.healthlog.android.screens.medications

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.HLEnvironment
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.stores.MedicationDetailRoute
import dev.healthlog.android.stores.markIntakeQuickUndoable
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.widgetshared.MedicationCapabilities
import java.io.IOException
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * No tap on "Take" goes unanswered: it is sent, it waits to be sent, or the page
 * says why not. Every test taps with a finger in one moment between the drawing
 * of the card and the answer of the server, and counts the doses of 08:00.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenCapture.SDK], qualifiers = "w402dp-h874dp-xhdpi")
class TakeTapTest {
    private val compose = createAndroidComposeRule(ComponentActivity::class.java)

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MedicationsFlowTest.EmptyActivity()).around(compose)
    private val world by lazy { MedicationsWorld() }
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
    fun release() {
        world.todayGate?.countDown()
        world.writeGate?.countDown()
        world.medicationsGate?.countDown()
        world.intakesGate?.countDown()
        world.historyGate?.countDown()
        HLClock.release()
    }

    private fun open() {
        compose.setContent { HLEnvironment { MedicationsTab(world.container) } }
        compose.waitForTag("medications.card.compliance.lis")
        settle()
    }

    private fun settle() {
        compose.waitFor { !store.isLoading }
        compose.settle()
    }

    private fun later(seconds: Long) = HLClock.hold(HLClock.now().plusSeconds(seconds), ScreenCapture.ZONE)

    /** The list is older than three minutes, and the server would not refuse a second dose by itself: it is read again first. */
    private fun letTheListGrowOld() {
        MedicationCapabilities.record(emptySet(), world.defaults)
        world.hasNoRowsOfNaproxen = true
        later(200)
    }

    private val take: SemanticsNodeInteraction
        get() = compose.onNode(hasContentDescription("${localized("med.dose.action.take")},", substring = true).and(hasClickAction()).and(hasAnyAncestor(hasTestTag("medications.card.nap"))))

    private val sent get() = world.asked.filter { it.method != "GET" && "\"medicationId\":\"nap\",\"scheduledFor\":\"2026-11-30T07:00:00Z\"" in it.body && "\"skipped\":true" !in it.body }
    private val waiting get() = runBlocking { world.container.outbox.snapshot() }
    private fun shows(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private val morning get() = store.todayIntakes.firstOrNull { it.medicationId == "nap" && it.scheduledAt.toString() == "2026-11-30T07:00:00Z" }?.status

    private fun waitForSent() = runCatching { compose.waitFor { sent.size == 1 } }.getOrElse {
        throw AssertionError("no dose was sent: marks ${store.isMarking("t-nap-1")}, loading ${store.isLoading}, error ${store.error}, waiting ${waiting.map { it.kind }}, writes ${world.asked.filter { it.method != "GET" }}", it)
    }

    private fun tap() {
        take.performScrollTo().performClick()
        compose.waitForIdle()
    }

    /** One dose, one write, and the way back is offered. */
    private fun assertTaken() {
        compose.waitFor { shows("hl.undoToast") }
        settle()
        assertEquals(IntakeStatus.taken, morning)
        assertEquals("one write for one dose", 1, sent.size)
        assertEquals(0, waiting.size)
    }

    @Test
    fun `while the list is read again the tap is sent`() {
        open()
        world.todayGate = CountDownLatch(1)
        compose.runOnIdle { Task { store.load(force = true) } }
        compose.waitFor { world.open.get() > 0 }
        tap()
        waitForSent()
        assertEquals("before the list is there", IntakeStatus.taken, morning)
        world.todayGate?.countDown()
        assertTaken()
    }

    /** An old server is asked first whether somebody was before. The dose is stored by then, and shows as taken. */
    @Test
    fun `with an old server the dose is stored before it is asked, and sent once`() {
        open()
        letTheListGrowOld()
        world.todayGate = CountDownLatch(1)
        world.intakesGate = CountDownLatch(1)
        tap()
        compose.waitFor { world.open.get() > 0 }
        assertEquals(listOf(OutboxKind.takeMedication), waiting.map { it.kind })
        assertEquals(IntakeStatus.taken, morning)
        take.assertIsNotEnabled()
        later(5)
        tap()
        world.todayGate?.countDown()
        world.intakesGate?.countDown()
        assertTaken()
    }

    /** Today's list leaves the card's dose out. The plan on the phone names the dose, and nobody is asked for it first. */
    @Test
    fun `without a row the dose is stored by the plan, before the first answer`() {
        world.todayLeavesNaproxenOut = true
        world.hasNoRowsOfNaproxen = true
        open()
        MedicationCapabilities.record(emptySet(), world.defaults)
        world.historyGate = CountDownLatch(1)
        world.intakesGate = CountDownLatch(1)
        tap()
        compose.waitFor { world.open.get() > 0 }
        assertEquals(listOf(OutboxKind.takeMedication), waiting.map { it.kind })
        world.intakesGate?.countDown()
        waitForSent()
        compose.waitFor { waiting.isEmpty() }
        assertEquals("one write for one dose", 1, sent.size)
    }

    /** Whatever became of today's list: the tap meant the slot. */
    @Test
    fun `an old list, one that is down and one without the dose do not matter to it`() {
        open()
        letTheListGrowOld()
        world.todayIsDown = true
        world.morningRow = null
        tap()
        waitForSent()
        compose.waitFor { shows("hl.undoToast") }
        assertEquals(IntakeStatus.taken, morning)
    }

    /** The finger is down when the list brings the dose under another row. */
    @Test
    fun `an answer under the finger does not take the tap`() {
        open()
        world.morningRow = "t-nap-new"
        take.performScrollTo().performTouchInput { down(center) }
        compose.runOnIdle { Task { store.load(force = true) } }
        compose.waitFor { store.todayIntakes.any { it.id == "t-nap-new" } }
        settle()
        take.performTouchInput { up() }
        waitForSent()
        assertTaken()
    }

    /** The card is a frame behind the store: its button still has the row that is gone. */
    @Test
    fun `a tap on a row that is gone is told`() {
        open()
        world.morningRow = "t-nap-new"
        compose.runOnIdle { Task { store.load(force = true) } }
        compose.waitFor { store.todayIntakes.any { it.id == "t-nap-new" } }
        settle()
        compose.runOnIdle { Task { store.markIntakeQuickUndoable("t-nap-1", IntakeStatus.taken) } }
        compose.waitFor { shows("hl.errorBanner") }
        assertEquals(IntakeStatus.pending, morning)
    }

    @Test
    fun `while the dose is on its way a second tap does nothing and a second dose is none`() {
        open()
        world.writeGate = CountDownLatch(1)
        tap()
        waitForSent()
        assertEquals("shown at once", IntakeStatus.taken, morning)
        take.assertIsNotEnabled()
        later(5)
        tap()
        assertTrue("a resting button does not open the page under it", shows("medications.card.nap"))
        world.writeGate?.countDown()
        assertTaken()
    }

    @Test
    fun `a server that fails leaves the dose waiting, and it shows as taken`() {
        open()
        for (failure in listOf<() -> Pair<Int, String>>({ 503 to """{"data":null,"error":"down"}""" }, { throw IOException("reset") })) {
            world.writeFails = failure
            tap()
            compose.waitFor { shows("hl.undoToast") }
            // Beside the undo of the round before, which waits as well.
            assertEquals(1, waiting.count { it.kind == OutboxKind.takeMedication })
            assertEquals(IntakeStatus.taken, morning)
            compose.onNodeWithTag("hl.undoToast.undo", useUnmergedTree = true).performClick()
            world.writeFails = null
            compose.waitFor { morning == IntakeStatus.pending }
            settle()
        }
    }

    @Test
    fun `a dose the server refuses is told, stays open, and the next tap counts`() {
        open()
        world.writeFails = { 422 to """{"data":null,"error":"no","meta":{"errorCode":"medications.intake.refused"}}""" }
        tap()
        compose.waitFor { shows("hl.errorBanner") }
        settle()
        assertTrue("still there after the list was read", shows("hl.errorBanner"))
        assertEquals("waiting ${waiting.map { it.kind }}, error ${store.error}", IntakeStatus.pending, morning)
        world.writeFails = null
        world.asked.clear()
        tap()
        assertTaken()
    }

    /** The list was asked for before the dose, and its answer comes after the refusal. */
    @Test
    fun `an answer about the list does not take the reason away`() {
        open()
        world.medicationsGate = CountDownLatch(1)
        compose.runOnIdle { Task { store.load(force = true) } }
        compose.waitFor { world.open.get() > 0 }
        world.writeFails = { 422 to """{"data":null,"error":"no","meta":{"errorCode":"medications.intake.refused"}}""" }
        tap()
        compose.waitFor { shows("hl.errorBanner") }
        world.medicationsGate?.countDown()
        settle()
        assertTrue("error ${store.error}", shows("hl.errorBanner"))
    }

    @Test
    fun `while the state of the doses is checked the buttons rest, and a tap opens nothing`() {
        open()
        later(300)
        world.todayGate = CountDownLatch(1)
        compose.runOnIdle { Task { store.loadOnForeground() } }
        compose.waitFor { store.doseConfirmation.isPending }
        take.assertIsNotEnabled()
        tap()
        assertTrue("the page under the button did not open", shows("medications.header.addButton"))
        world.todayGate?.countDown()
        settle()
        take.assertIsEnabled()
        tap()
        assertTaken()
    }

    /** What the touch probe called silent: the form already covers the button, and the same question once more changes nothing. */
    @Test
    fun `with the dose done the button opens the form, once however often it is asked`() {
        open()
        world.takenElsewhereVia = "WEB"
        tap()
        compose.waitFor { shows("hl.errorBanner") }
        settle()
        val before = world.asked.count { it.method != "GET" }
        tap()
        compose.waitForTag("med.intake_form.save")
        // Not only the card behind it says whose dose it is.
        compose.onNode(hasText("Naproxen").and(hasAnyAncestor(hasAnyDescendant(hasTestTag("med.intake_form.save"))))).assertExists()
        compose.runOnUiThread { take.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!() }
        compose.waitForIdle()
        assertEquals(1, compose.onAllNodesWithTag("med.intake_form.save").fetchSemanticsNodes().size)
        assertEquals("a form records nothing by itself", before, world.asked.count { it.method != "GET" })
    }

    @Test
    fun `on the page of the medication the tap is answered too`() {
        open()
        compose.runOnIdle { world.container.appRouter.openMedicationDetail(MedicationDetailRoute("nap", MedicationDetailRoute.Focus.overview)) }
        compose.waitForTag("med.history.showAll")
        settle()
        letTheListGrowOld()
        world.morningRow = null
        compose.onNodeWithTag("MedicationDetail.dose.take").performScrollTo().performClick()
        waitForSent()
        compose.waitFor { shows("hl.undoToast") }
    }
}
