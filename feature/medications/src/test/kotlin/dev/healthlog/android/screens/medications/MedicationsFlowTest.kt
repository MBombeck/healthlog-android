package dev.healthlog.android.screens.medications

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEnvironment
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.MedicationSettledDose
import dev.healthlog.android.models.MedicationTapDose
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.stores.MedicationDetailRoute
import dev.healthlog.android.stores.openMedicationsList
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

/** What the buttons do: the requests they send, what the page shows after, and the way back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenCapture.SDK], qualifiers = "w402dp-h874dp-xhdpi")
class MedicationsFlowTest {
    private val compose = createAndroidComposeRule(ComponentActivity::class.java)

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(EmptyActivity()).around(compose)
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
    fun release() = HLClock.release()

    private fun open() {
        compose.setContent { HLEnvironment { MedicationsTab(world.container) } }
        compose.waitForTag("medications.card.compliance.lis")
        settle()
    }

    private fun settle() {
        compose.waitFor { !store.isLoading }
        compose.settle()
    }

    private fun openPage(id: String, focus: MedicationDetailRoute.Focus = MedicationDetailRoute.Focus.overview) {
        open()
        compose.runOnIdle { world.container.appRouter.openMedicationDetail(MedicationDetailRoute(id, focus)) }
        compose.waitForTag("med.history.showAll")
        settle()
    }

    private fun writes() = world.asked.filter { it.method != "GET" }
    private fun onCard(id: String, label: String) =
        compose.onNode(hasContentDescription(label, substring = true).and(hasClickAction()).and(hasAnyAncestor(hasTestTag("medications.card.$id"))))

    /** "No active medications" is a statement about somebody's treatment, and nobody knows. */
    @Test
    fun `a list that could not be read is not one without medications`() {
        world.mode = MedicationsWorld.Mode.broken
        compose.setContent { HLEnvironment { MedicationsTab(world.container) } }
        compose.waitForTag("async.list.error.retry")
        assertTrue(compose.onAllNodes(hasText(localized("medications.section.active.empty.title"))).fetchSemanticsNodes().isEmpty())
        world.mode = MedicationsWorld.Mode.filled
        compose.onNodeWithTag("async.list.error.retry").performClick()
        compose.waitForTag("medications.card.compliance.lis")
    }

    @Test
    fun `taken books the overdue dose, not the one of the evening, and undo gives it back`() {
        open()
        onCard("nap", localized("med.dose.action.take")).performScrollTo().performClick()
        compose.waitFor { writes().isNotEmpty() }
        val morning = "\"medicationId\":\"nap\",\"scheduledFor\":\"2026-11-30T07:00:00Z\""
        assertTrue(writes().single().toString(), morning in writes().single().body)
        compose.waitForTag("hl.undoToast")
        assertEquals(IntakeStatus.taken, store.todayIntakes.first { it.id == "t-nap-1" }.status)
        compose.onNodeWithTag("hl.undoToast.undo", useUnmergedTree = true).performClick()
        compose.waitFor { writes().size == 2 }
        compose.waitFor { store.todayIntakes.first { it.id == "t-nap-1" }.status == IntakeStatus.pending }
    }

    @Test
    fun `one taken as needed has no skip and is booked for now`() {
        open()
        compose.onAllNodes(hasContentDescription(localized("med.dose.action.skip"), substring = true).and(hasClickAction()).and(hasAnyAncestor(hasTestTag("medications.card.ibu")))).fetchSemanticsNodes().let { assertEquals(0, it.size) }
        onCard("ibu", localized("med.dose.action.take")).performScrollTo().performClick()
        compose.waitFor { writes().isNotEmpty() }
        assertEquals("/api/medications/intake/bulk", writes().single().path)
        assertTrue(writes().single().body, "\"scheduledFor\":\"2026-11-30T09:41:00Z\"" in writes().single().body)
    }

    /** Lisinopril is taken at 08:05, and its next dose is tomorrow at 08:00. A dose "for now" would stand on no slot. */
    @Test
    fun `with today done and the next dose far ahead the button opens the form and books nothing`() {
        open()
        val tomorrow = MedicationTapDose.words(Instant.parse("2026-12-01T07:00:00Z"), HLClock.now())
        // It books none, so it names none as its own. The strip above says when the next one is.
        compose.onNode(hasTestTag("medications.action.dose").and(hasAnyAncestor(hasTestTag("medications.card.lis"))), useUnmergedTree = true).assertDoesNotExist()
        onCard("lis", localized("med.dose.action.take")).performScrollTo().assert(hasContentDescription(tomorrow, substring = true).not()).performClick()
        compose.waitForTag("med.intake_form.save")
        assertTrue(writes().isEmpty())
    }

    /** Free, a skip reaches six hours ahead. The button names tomorrow's dose, so that is the one the form skips. */
    @Test
    fun `skipped on a card skips the dose it names, however far ahead`() {
        open()
        onCard("lis", localized("med.dose.action.skip")).performScrollTo().performClick()
        compose.waitForTag("med.intake_form.save")
        compose.waitFor { compose.onAllNodes(hasTestTag("med.intake_form.save").and(isEnabled())).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("med.intake_form.save").performClick()
        compose.waitFor { writes().isNotEmpty() }
        val write = writes().single()
        assertTrue(write.body, "\"scheduledFor\":\"2026-12-01T07:00:00Z\"" in write.body && "\"skipped\":true" in write.body)
    }

    /** Nothing is left of the day and nothing in reach: there is nothing to skip, and that is no reason to record a take. */
    @Test
    fun `a form opened to skip never turns into one that takes`() {
        open()
        val form = IntakeFormState(store, "lis", startsWithSkip = true, cameFor = null)
        form.seedSelection()
        runBlocking { form.loadDaySlots() }
        assertTrue(form.isSkipped)
        assertFalse(form.canSave)
        assertFalse("nobody changed a thing", form.isDirty)
    }

    /** The page offers what the card offers: the way into the form, and no dose named as booked. */
    @Test
    fun `on the page too the buttons open the form when today is done`() {
        openPage("lis")
        compose.onNodeWithTag("MedicationDetail.dose.named", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("MedicationDetail.dose.skip").performScrollTo().performClick()
        compose.waitForTag("med.intake_form.save")
        assertTrue(writes().isEmpty())
    }

    /** The head named the dose that was just skipped as the next one, for as long as the page stood open. */
    @Test
    fun `after a skip in the form the page names the dose after it`() {
        openPage("lis")
        fun next(day: String) = hasText(localized("med.card.schedule.daily.next.label"))
            .and(hasText(MedicationCard.relativeDateTime(Instant.parse(day), HLClock.now(), ScreenCapture.ZONE), substring = true, ignoreCase = true))
        compose.onNode(next("2026-12-01T07:00:00Z")).assertExists()
        compose.onNodeWithTag("MedicationDetail.dose.skip").performScrollTo().performClick()
        compose.waitForTag("med.intake_form.save")
        compose.waitFor { compose.onAllNodes(hasTestTag("med.intake_form.save").and(isEnabled())).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("med.intake_form.save").performClick()
        compose.waitFor { compose.onAllNodes(next("2026-12-02T07:00:00Z")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(next("2026-12-01T07:00:00Z")).assertDoesNotExist()
    }

    /** The phone is in Berlin, the account in Tokyo. The server plans in Tokyo, and so the card and the form speak. */
    @Test
    fun `card and form name a dose in the zone of the account`() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        val slot = Instant.parse("2026-11-29T22:00:00Z")
        val medication = Medication(id = "mag", name = "Magnesium", dose = "400 mg", schedule = MedicationSchedule(listOf(TimeOfDay(7, 0))), active = true)
        compose.setContent {
            HLEnvironment {
                MedicationCard(
                    medication, ActiveMedicationDisplayState.aktiv, scheduleSummary = "Daily", compliance = null, lastTakenAt = null, onOpen = {}, onHistory = {},
                    onComplianceTap = {}, onMarkTaken = {}, onMarkSkipped = {}, onArchive = {}, tapSlot = slot, profileTimeZone = tokyo,
                )
            }
        }
        val seven = HLTimeFormat.clock(7 * 60, UserDefaults.standard)
        compose.onNode(hasTestTag("medications.action.dose").and(hasText(localized("med.ledger.for_dose", seven))), useUnmergedTree = true).assertExists()
        assertEquals(seven, MedicationIntakeForm.clock(IntakeSlotAttribution.Slot(TimeOfDay(7, 0), slot, gapMinutes = 640.0), HLClock.now(), tokyo))
    }

    @Test
    fun `with another time the dose the form was opened for is no more than any other`() {
        open()
        val tomorrow = Instant.parse("2026-12-01T07:00:00Z")
        fun form(cameFor: Instant?) = IntakeFormState(store, "lis", startsWithSkip = true, cameFor = cameFor).also { state ->
            state.seedSelection()
            runBlocking { state.loadDaySlots() }
        }
        val opened = form(cameFor = tomorrow)
        assertEquals(tomorrow, opened.attribution.scheduledFor)
        assertTrue(opened.canSave)
        opened.takenAt = opened.takenAt.minusSeconds(3_600)
        assertFalse(opened.canSkip || opened.attribution is IntakeSlotAttribution.Skip)
        assertFalse("opened freely", form(cameFor = null).canSkip)
    }

    @Test
    fun `the long press on a card opens its menu, the one on its buttons the form`() {
        open()
        compose.onNodeWithTag("medications.card.lis").performTouchInput { longClick(topCenter) }
        compose.onAllNodesWithText(localized("medications.row.action.archive")).onFirst().assertIsDisplayed()
        compose.onAllNodesWithText(localized("medications.row.action.hide")).onFirst().performClick()
        compose.waitFor { compose.onAllNodesWithTag("medications.card.lis").fetchSemanticsNodes().isEmpty() }
        assertTrue(world.container.medicationVisibilityStore.isHidden("lis"))

        onCard("nap", localized("med.dose.action.take")).performScrollTo().performTouchInput { longClick() }
        assertEquals(0, compose.onAllNodesWithText(localized("medications.row.action.archive")).fetchSemanticsNodes().size)
        compose.onAllNodesWithText(localized("med.card.action.deviating_dose")).onFirst().performClick()
        compose.waitForTag("med.intake_form.outcome")
        // 10:41, and 08:00 is what "Take" on the card is about.
        compose.onNodeWithText(localized("med.intake_form.count_near", HLTimeFormat.clock(8 * 60, UserDefaults.standard))).assertExists()
        assertTrue(writes().isEmpty())
    }

    /** The form over the card of Naproxen, whose 08:00 dose is open at 10:41. */
    private fun openForm() {
        open()
        onCard("nap", localized("med.dose.action.take")).performScrollTo().performTouchInput { longClick() }
        compose.onAllNodesWithText(localized("med.card.action.deviating_dose")).onFirst().performClick()
        compose.waitForTag("med.intake_form.save")
    }

    @Test
    fun `without the doses of the day the form leaves the slot to the server`() {
        world.historyIsDown = true
        openForm()
        compose.waitFor { world.asked.any { it.path.startsWith("/api/medications/nap/dose-history") } }
        compose.waitFor { compose.onAllNodes(hasTestTag("med.intake_form.save").and(isEnabled())).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("no word about an extra dose", 0, compose.onAllNodesWithText(localized("med.intake_form.extra_dose")).fetchSemanticsNodes().size)
        compose.onNodeWithTag("med.intake_form.save").performClick()
        compose.waitFor { writes().isNotEmpty() }
        val write = writes().single()
        assertEquals("/api/medications/nap/intake", write.path)
        for (field in listOf("extraDose", "scheduledFor", "forceSlotInstant")) assertFalse("$field in ${write.body}", field in write.body)
        assertTrue(write.body, "\"skipped\":false" in write.body)
    }

    @Test
    fun `nothing is saved before the doses of the day are there`() {
        val gate = CountDownLatch(1)
        world.historyGate = gate
        openForm()
        compose.onNodeWithTag("med.intake_form.save").assertIsNotEnabled()
        gate.countDown()
        compose.waitForTag("med.intake_form.outcome")
        compose.onNodeWithTag("med.intake_form.save").assertIsEnabled()
    }

    /** No answer came since 18:12. The card shows it, and whoever hears the card has to know it too. */
    @Test
    fun `an old state is heard as old`() {
        val medication = Medication(id = "ram", name = "Ramipril", dose = "5 mg", schedule = MedicationSchedule(emptyList<TimeOfDay>()), active = true)
        compose.setContent {
            HLEnvironment {
                MedicationCard(
                    medication, ActiveMedicationDisplayState.aktiv, scheduleSummary = "Daily", compliance = null, lastTakenAt = null, onOpen = {}, onHistory = {},
                    onComplianceTap = {}, onMarkTaken = {}, onMarkSkipped = {}, onArchive = {}, doseStateAsOfLabel = "As of 18:12",
                )
            }
        }
        compose.onNode(hasTestTag("medications.card.ram").and(hasContentDescription("As of 18:12", substring = true))).assertExists()
    }

    /** 11:41 for 12:00, and the server has not heard of it: its next dose is still the one of today. */
    @Test
    fun `a dose taken early is not the next one any more`() {
        val noon = Instant.parse("2026-11-30T11:00:00Z")
        val medication = Medication(
            id = "mag", name = "Magnesium", dose = "400 mg", schedule = MedicationSchedule(listOf(TimeOfDay(12, 0))), active = true, nextDueAt = noon,
        )
        var isTaken by mutableStateOf(false)
        compose.setContent {
            HLEnvironment {
                MedicationCard(
                    medication, ActiveMedicationDisplayState.aktiv, scheduleSummary = "Daily", compliance = null, lastTakenAt = null, onOpen = {}, onHistory = {},
                    onComplianceTap = {}, onMarkTaken = {}, onMarkSkipped = {}, onArchive = {}, takenToday = isTaken,
                    settledDoses = if (isTaken) listOf(MedicationSettledDose("mag", noon)) else emptyList(),
                )
            }
        }
        val today = MedicationCard.relativeDateTime(noon, HLClock.now())
        compose.onNode(hasText(today, substring = true), useUnmergedTree = true).assertExists()
        compose.runOnIdle { isTaken = true }
        compose.waitForIdle()
        compose.onNode(hasText(today, substring = true), useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(hasText(MedicationCard.relativeDateTime(noon.plusSeconds(86_400), HLClock.now()), substring = true), useUnmergedTree = true).assertExists()
    }

    /** Past midnight "Take" may mean last evening's dose. Who taps has to know before. */
    @Test
    fun `the buttons say which dose they are about, with the day when it is another one`() {
        val now = HLClock.now()
        val medication = Medication(id = "mag", name = "Magnesium", dose = "400 mg", schedule = MedicationSchedule(listOf(TimeOfDay(23, 30))), active = true)
        var slot by mutableStateOf(now.minusSeconds(86_400))
        compose.setContent {
            HLEnvironment {
                MedicationCard(
                    medication, ActiveMedicationDisplayState.aktiv, scheduleSummary = "Daily", compliance = null, lastTakenAt = null, onOpen = {}, onHistory = {},
                    onComplianceTap = {}, onMarkTaken = {}, onMarkSkipped = {}, onArchive = {}, tapSlot = slot,
                )
            }
        }
        val yesterday = MedicationTapDose.words(slot, now)
        assertTrue(yesterday, HLDateFormat.dayMonth(slot, now) in yesterday)
        compose.onNode(hasTestTag("medications.action.dose").and(hasText(yesterday)), useUnmergedTree = true).assertExists()
        for (word in listOf("med.dose.action.take", "med.dose.action.skip")) {
            compose.onNode(hasContentDescription("${localized(word)}, Magnesium 400 mg, $yesterday")).assertExists()
        }
        compose.runOnIdle { slot = now }
        compose.waitForIdle()
        val today = MedicationTapDose.words(now, now)
        assertFalse(today, HLDateFormat.dayMonth(now, now) in today)
        compose.onNode(hasTestTag("medications.action.dose").and(hasText(today)), useUnmergedTree = true).assertExists()
    }

    /** 23:30 of yesterday and 23:30 of today are the same words without the day. */
    @Test
    fun `the form names the day of a dose that is not of the chosen one`() {
        val taken = Instant.parse("2026-11-30T23:10:00Z")
        val yesterday = Instant.parse("2026-11-30T22:30:00Z")
        fun slot(at: Instant) = IntakeSlotAttribution.Slot(TimeOfDay(23, 30), at, gapMinutes = 40.0)
        fun lines(at: Instant) = listOf(IntakeSlotAttribution.Counted(slot(at)), IntakeSlotAttribution.Late(slot(at)), IntakeSlotAttribution.Skip(slot(at)))
            .map { MedicationIntakeForm.line(it, taken).orEmpty() } + MedicationIntakeForm.countNearTitle(slot(at), taken)
        val day = HLDateFormat.dayMonth(yesterday, taken)
        for (line in lines(yesterday)) assertTrue(line, day in line)
        val tonight = yesterday.plusSeconds(86_400)
        for (line in lines(tonight)) assertFalse(line, HLDateFormat.dayMonth(tonight, taken) in line)
    }

    /** Six cards with "Take" on each are six different buttons for somebody who hears them. */
    @Test
    fun `a button says which medication it is for`() {
        open()
        val take = localized("med.dose.action.take")
        for ((id, name) in listOf("nap" to "Naproxen 250 mg", "tru" to "Trulicity 1,5 mg")) {
            compose.onNode(hasContentDescription("$take, $name", substring = true).and(hasAnyAncestor(hasTestTag("medications.card.$id")))).assertExists()
        }
    }

    @Test
    fun `the page opens from the card and asks for what iOS asks for`() {
        open()
        world.asked.clear()
        compose.onNodeWithTag("medications.card.lis").performTouchInput { down(topCenter); up() }
        compose.waitForTag("related.row.medication")
        settle()
        compose.waitFor { world.asked.any { it.path.substringBefore('?').endsWith("/side-effects") } && world.asked.any { it.path.endsWith("/phase-config") } }
        assertEquals(
            listOf(
                "/api/medications/lis", "/api/medications/lis/compliance", "/api/medications/lis/dose-history", "/api/medications/lis/efficacy",
                "/api/medications/lis/glp1", "/api/medications/lis/intake", "/api/medications/lis/inventory", "/api/medications/lis/phase-config",
                "/api/medications/lis/side-effects",
            ),
            world.asked.map { it.path.substringBefore('?') }.distinct().sorted(),
        )
    }

    @Test
    fun `take on the page settles the dose the server names`() {
        openPage("nap")
        compose.onNodeWithTag("MedicationDetail.dose.take").performScrollTo().performClick()
        compose.waitFor { writes().isNotEmpty() }
        assertEquals("/api/medications/intake/bulk", writes().first().path)
        compose.waitForTag("hl.undoToast")
    }

    /** iOS says it on the first page only; here the mark jumped back and nobody said why. */
    @Test
    fun `a refused dose is told on the page too, with the time and without a wrong source`() {
        openPage("nap")
        world.takenElsewhereVia = "APP"
        compose.onNodeWithTag("MedicationDetail.dose.skip").performScrollTo().performClick()
        compose.waitForTag("hl.errorBanner")
        settle()
        assertEquals("not \"(iPhone)\": the server says APP for this phone too", "Already taken at 10:30 AM", bannerText())
        assertEquals("the dose shows as taken", IntakeStatus.taken, store.todayIntakes.first { it.id == "t-nap-1" }.status)

        // "Try again" reads the page once more, and what was read goes.
        val again = compose.onNodeWithTag("hl.errorBanner").fetchSemanticsNode().config[SemanticsActions.CustomActions].first()
        compose.runOnUiThread { again.action() }
        compose.waitFor { compose.onAllNodesWithTag("hl.errorBanner").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `so is a refused mark in the history, and both histories are read again`() {
        openPage("lis")
        settle()
        world.takenElsewhereVia = "WEB"
        world.asked.clear()
        // A dose that was skipped.
        compose.onAllNodes(hasText("Nov 27", substring = true)).onFirst().performScrollTo().performTouchInput { longClick() }
        compose.onAllNodesWithText(localized("Mark as taken")).onFirst().performClick()
        compose.waitForTag("hl.errorBanner")
        settle()
        assertEquals("Already taken at 10:30 AM (web)", bannerText())
        assertTrue("by its slot", "\"scheduledFor\":\"2026-11-27T07:00:00Z\"" in writes().single().body)
        compose.waitFor { world.asked.any { "/lis/dose-history" in it.path } && world.asked.any { "/lis/intake?limit=200" in it.path } }
    }

    @Test
    fun `the card rests while a dose of its medication is on its way`() {
        open()
        val gate = CountDownLatch(1)
        world.writeGate = gate
        onCard("nap", localized("med.dose.action.take")).performScrollTo().performClick()
        compose.waitFor { writes().size == 1 }
        // The buttons already stand for the dose of the evening.
        onCard("nap", localized("med.dose.action.take")).assertIsNotEnabled()
        onCard("nap", localized("med.dose.action.skip")).assertIsNotEnabled()
        gate.countDown()
        compose.waitFor { !store.isMarking("t-nap-1") }
        onCard("nap", localized("med.dose.action.take")).assertIsEnabled()
        assertEquals(1, writes().size)
    }

    /** What the banner says, with plain spaces: the formats write a narrow one before AM. */
    private fun bannerText(): String? = compose.onNodeWithTag("hl.errorBanner").fetchSemanticsNode().config
        .getOrNull(SemanticsProperties.StateDescription)?.replace(Regex("[\\u202f\\u00a0]"), " ")

    @Test
    fun `an entry is deleted at once and offers the way back`() {
        openPage("lis")
        compose.onAllNodes(hasText("10:20", substring = true).or(hasText("11:20", substring = true))).onFirst().performScrollTo().performTouchInput { longClick() }
        compose.onAllNodesWithText(localized("Delete")).onFirst().performClick()
        compose.waitFor { writes().any { it.method == "DELETE" } }
        assertEquals("the row is read first, and goes only in the state that was read", "/api/medications/lis/intake/h2?expectedSyncVersion=3", writes().single { it.method == "DELETE" }.path)
        compose.waitFor { world.container.undoCoordinator.current != null }
    }

    @Test
    fun `ending asks first`() {
        openPage("lis")
        compose.onNodeWithTag("MedicationDetail.menu").performClick()
        compose.onNodeWithTag("MedicationDetail.menu.end").performClick()
        assertTrue(writes().isEmpty())
        compose.onAllNodesWithText(localized("med.lifecycle.end.confirm.cta")).onFirst().performClick()
        compose.waitFor { writes().isNotEmpty() }
        assertEquals("/api/medications/lis/courses/end", writes().first().path)
    }

    @Test
    fun `a reminder lands on the card with its dose`() {
        open()
        compose.runOnIdle { world.container.appRouter.openMedicationsList("tru", Instant.parse("2026-11-30T09:00:00Z")) }
        compose.waitForIdle()
        compose.onNodeWithTag("medications.card.tru").assertIsDisplayed()
        assertEquals(null, world.container.appRouter.pendingMedicationLanding)
    }

    @Test
    fun `the whole history is a page, and back leads to the medication`() {
        openPage("lis")
        compose.onNodeWithTag("med.history.showAll").performScrollTo().performClick()
        compose.waitFor { compose.onAllNodesWithTag("med.history.showAll").fetchSemanticsNodes().isEmpty() }
        assertNotNull(compose.onAllNodesWithText(localized("History")).fetchSemanticsNodes().firstOrNull())
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForTag("med.history.showAll")
        assertEquals(1, world.container.appRouter.medsPath.size)
    }

    @Test
    fun `a row moved past its neighbour sends the new order and the state it was made from`() {
        open()
        compose.onNodeWithTag("medications.header.customizeButton").performClick()
        compose.waitForTag("medications.layout.handle.lis")
        compose.onNodeWithTag("medications.layout.handle.lis").performTouchInput { swipe(center, center.copy(y = center.y + height * 1.4f), durationMillis = 400) }
        compose.waitFor { writes().isNotEmpty() }
        val write = writes().single()
        assertEquals("PUT /api/medications/layout", "${write.method} ${write.path}")
        assertTrue(write.body, "\"order\":[\"nap\",\"lis\"," in write.body && "\"baseUpdatedAt\":\"2026-11-01T08:00:00Z\"" in write.body)
    }

    /** So the module needs no test manifest. */
    internal class EmptyActivity : ExternalResource() {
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
