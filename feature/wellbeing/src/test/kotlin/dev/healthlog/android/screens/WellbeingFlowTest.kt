package dev.healthlog.android.screens

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.HLEnvironment
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSheetBar
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.models.mentalhealth.MentalHealthAttribution
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.screens.cycle.CycleCalendarGrid
import dev.healthlog.android.screens.mentalhealth.answer
import dev.healthlog.android.screens.mood.EditMoodSheet
import dev.healthlog.android.screens.mood.MoodCopy
import dev.healthlog.android.screens.mood.MoodScreen
import dev.healthlog.android.stores.MentalHealthStore
import dev.healthlog.android.stores.WellbeingRoute
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the buttons do: the requests they send, what the page shows after, and the way back. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenCapture.SDK], qualifiers = "w402dp-h874dp-xhdpi")
class WellbeingFlowTest : WellbeingTest() {
    private val compose = createAndroidComposeRule(ComponentActivity::class.java)

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(EmptyActivity()).around(compose)
    private val world by lazy { WellbeingWorld() }

    @After
    fun letGo() = world.close()

    private fun show(content: @Composable () -> Unit) = compose.setContent { HLEnvironment { content() } }

    private fun writes() = world.asked.filter { it.method != "GET" }

    private fun openCycle() {
        show { WellbeingStack(world.container, WellbeingRoute.cycle) }
        val store = world.container.cycleStore
        compose.waitFor { store.calendar != null && !store.isLoading }
    }

    @Test
    fun `a tap on a face is a saved mood, and what is added goes onto the same entry`() {
        with(world.container) { show { Sheet(true, onDismiss = {}) { MoodScreen(moodStore, moodTagCatalogStore, moodTagManagementStore) } } }
        compose.waitForTag("mood.face.4")
        compose.waitFor { !world.container.moodStore.isLoading }
        compose.tap("mood.face.4")
        compose.waitForTag("mood.annotate.done")
        val logged = writes().single()
        assertEquals("POST /api/mood-entries", "${logged.method} ${logged.path}")
        assertTrue(logged.body, """"mood":"GUT"""" in logged.body)
        assertEquals(localized("undo.mood.logged"), world.container.undoCoordinator.current?.message)

        compose.onNode(hasContentDescription(localized("%@: %@", localized("mood.tagCategory.feelings"), localized("mood.tag.happy")))).performScrollTo().performClick()
        compose.tap("mood.annotate.done")
        compose.waitFor { writes().size == 2 }
        val added = writes().last()
        assertEquals("PUT /api/mood-entries/mood-new", "${added.method} ${added.path}")
        assertTrue(added.body, """"tagKeys":["happy"]""" in added.body)
        assertFalse(added.body, "ratedFactors" in added.body)
    }

    private fun openMood() {
        with(world.container) { show { Sheet(true, onDismiss = {}) { MoodScreen(moodStore, moodTagCatalogStore, moodTagManagementStore) } } }
        compose.waitForTag("mood.face.4")
        compose.waitFor { !world.container.moodStore.isLoading }
        compose.tap("mood.face.4")
        compose.waitForTag("mood.annotate.done")
    }

    /** Who works by ear or by voice calls a button by the word that stands on it. iOS 1.8.0 said "Very good" for "Great". */
    @Test
    fun `a face is read out by the word under it, and where on the scale it is`() {
        with(world.container) { show { Sheet(true, onDismiss = {}) { MoodScreen(moodStore, moodTagCatalogStore, moodTagManagementStore) } } }
        compose.waitForTag("mood.face.4")
        for (score in 1..5) {
            compose.onNode(hasTestTag("mood.face.$score").and(hasContentDescription(MoodCopy.scoreLabel(score))))
                .assert(hasStateDescription(localized("%lld of 5", score)))
        }
    }

    /** iOS says only "Offline" in red, and nobody knows whether the entry is kept. */
    @Test
    fun `an entry that waits says that it is kept, and nothing is red`() {
        with(world.container) { show { Sheet(true, onDismiss = {}) { MoodScreen(moodStore, moodTagCatalogStore, moodTagManagementStore) } } }
        compose.waitForTag("mood.face.4")
        compose.waitFor { !world.container.moodStore.isLoading }
        world.mode = WellbeingWorld.Mode.broken
        compose.tap("mood.face.4")
        compose.waitForTag("mood.annotate.done")
        compose.onNode(hasText(localized("medication.quick_mark.queued"))).assertExists()
        compose.onNodeWithTag("hl.errorBanner").assertDoesNotExist()
    }

    /** iOS 1.7 logs a second entry, the server answers 409, and the wrong face stays. */
    @Test
    fun `another face corrects the entry that is open`() {
        openMood()
        compose.tap("mood.face.4")
        compose.tap("mood.face.2")
        compose.waitFor { writes().size == 2 }
        compose.waitForIdle()
        assertEquals(listOf("POST /api/mood-entries", "PUT /api/mood-entries/mood-new"), writes().map { "${it.method} ${it.path}" })
        assertTrue(writes().last().body, "SCHLECHT" in writes().last().body)
    }

    /** iOS 1.7 closes the sheet, and the note is gone. */
    @Test
    fun `a note that was not sent is not lost without a question`() {
        openMood()
        compose.onNodeWithTag("mood.annotate.note").performScrollTo().performTextInput("Long day")
        compose.onNodeWithTag(HLSheetBar.closeIdentifier).performClick()
        compose.waitFor { compose.onAllNodes(hasText(localized("form.discard.confirm.discard"))).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, writes().size)
    }

    /** The server refuses: the panel stays with what was typed, and the banner says why. */
    @Test
    fun `a note the server refuses stays on the page`() {
        openMood()
        compose.onNodeWithTag("mood.annotate.note").performScrollTo().performTextInput("Long day")
        world.mode = WellbeingWorld.Mode.refusing
        compose.tap("mood.annotate.done")
        compose.waitFor { writes().size == 2 && world.container.moodStore.error != null }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("mood.annotate.note").fetchSemanticsNodes().isNotEmpty())
    }

    /** The scenario of HealthLogTests/Screens/EditMoodSheetRoundTripTests.swift: what nobody touched goes back as it came. */
    @Test
    fun `an entry saved without a change keeps its tags, its scores and its note`() {
        val store = world.container.moodStore
        val tags = world.container.moodTagCatalogStore
        var isOpen by mutableStateOf(true)
        show {
            LaunchedEffect(Unit) { store.load() }
            Sheet(store.entries.firstOrNull { it.id == "mood-1" }?.takeIf { isOpen }, onDismiss = {}) { EditMoodSheet(it, store, tags) { isOpen = false } }
        }
        compose.waitForTag(HLSheetBar.confirmIdentifier)
        compose.waitFor { tags.didLoad }
        compose.onNodeWithTag(HLSheetBar.confirmIdentifier).performClick()
        compose.waitFor { !isOpen }
        val saved = writes().single()
        assertEquals("PUT /api/mood-entries/mood-1", "${saved.method} ${saved.path}")
        for (part in listOf(""""tagKeys":["slept_well"]""", """"ratedFactors":[{"key":"factor_stress","rating":2}]""", """"note":"Früh raus, lange am Wasser gesessen"""")) {
            assertTrue(saved.body, part in saved.body)
        }
    }

    @Test
    fun `a check-in shows where help is before anything else, with the numbers of the server`() {
        world.crisis = """{"emergencyNumber":"911","resources":[{"id":"lifeline988","contacts":["988"]}]}"""
        show { WellbeingStack(world.container, WellbeingRoute.mentalWellbeing) }
        compose.answer(MentalHealthInstrument.phq9, List(8) { 0 } + 1)
        compose.tap("mentalHealth.submit")
        compose.waitForTag("mentalHealth.crisisCard")
        assertTrue(writes().single().body, """"items":[0,0,0,0,0,0,0,0,1]""" in writes().single().body)
        assertTrue(compose.onAllNodes(hasText("988")).fetchSemanticsNodes().isNotEmpty())
        val card = compose.onNodeWithTag("mentalHealth.crisisCard").fetchSemanticsNode().boundsInRoot.top
        val score = compose.onNodeWithTag("mentalHealth.result.totalScore", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        assertTrue(card < score)
    }

    /** The licences demand the line in their own words, whoever the questions came from. */
    @Test
    fun `whose words these are stands before the questions and under the result, with a translation of the server too`() {
        Locale.setDefault(Locale.GERMANY)
        show { WellbeingStack(world.container, WellbeingRoute.mentalWellbeing) }
        // The WHO-5 stands for a server that does not send the line yet.
        fun line(instrument: MentalHealthInstrument) = if (instrument == MentalHealthInstrument.who5) MentalHealthAttribution.who5 else "Erfundene Angabe des Servers"
        for (instrument in MentalHealthInstrument.entries) {
            fun shown() = compose.onAllNodes(hasText(line(instrument), substring = true)).fetchSemanticsNodes().isNotEmpty()
            compose.tap("mentalHealth.choose.${instrument.keySegment}")
            compose.waitForTag("mentalHealth.intro.continue")
            assertTrue("a translation of the server", instrument.wording(`in` = AppLanguage.de) != null)
            compose.waitFor { shown() }
            compose.tap("mentalHealth.intro.continue")
            repeat(instrument.itemCount) { compose.tap("mentalHealth.item.$it.option.1") }
            compose.tap("mentalHealth.submit")
            compose.waitForTag("mentalHealth.result.disclaimer")
            compose.waitFor { shown() }
            world.container.mentalHealthStore.backToChoose()
        }
    }

    /** What is sent is the value of the answer, never its place on the page: the sum would be upside down. */
    @Test
    fun `the best answer of the WHO-5 and the SCI stands first and sends its own value`() {
        show { WellbeingStack(world.container, WellbeingRoute.mentalWellbeing) }
        for ((instrument, best) in listOf(MentalHealthInstrument.who5 to 5, MentalHealthInstrument.sci to 4)) {
            compose.tap("mentalHealth.choose.${instrument.keySegment}")
            compose.tap("mentalHealth.intro.continue")
            repeat(instrument.itemCount) { item ->
                compose.waitForTag("mentalHealth.item.$item.option.$best")
                val tops = (best downTo 0).map { compose.onNodeWithTag("mentalHealth.item.$item.option.$it").fetchSemanticsNode().positionInRoot.y }
                assertEquals("${instrument.rawValue} $item", tops.sorted(), tops)
                compose.tap("mentalHealth.item.$item.option.$best")
            }
            compose.tap("mentalHealth.submit")
            compose.waitForTag("mentalHealth.result.disclaimer")
            val body = writes().last().body
            assertTrue(body, """"items":[${List(instrument.itemCount) { best }.joinToString(",")}]""" in body)
            world.container.mentalHealthStore.backToChoose()
        }
    }

    @Test
    fun `answers are not lost without a question`() {
        show { WellbeingStack(world.container, WellbeingRoute.mentalWellbeing) }
        compose.answer(MentalHealthInstrument.gad7, listOf(1))
        compose.onNodeWithTag("mentalHealth.abort").performClick()
        compose.waitFor { compose.onAllNodes(hasText(localized("mentalHealth.abort.confirm.discard"))).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(MentalHealthStore.Phase.form, world.container.mentalHealthStore.phase)
        compose.onAllNodes(hasText(localized("mentalHealth.abort.confirm.discard"))).onFirst().performClick()
        compose.waitFor { world.container.mentalHealthStore.phase == MentalHealthStore.Phase.choose }
        assertTrue(writes().isEmpty())
    }

    /** The question that leaves is still under the finger for a moment. */
    @Test
    fun `a second tap on an answer does not answer the question after it`() {
        show { WellbeingStack(world.container, WellbeingRoute.mentalWellbeing) }
        compose.answer(MentalHealthInstrument.gad7, emptyList())
        compose.waitForTag("mentalHealth.item.0.option.1")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("mentalHealth.item.0.option.1").performClick()
        compose.mainClock.advanceTimeBy(48)
        compose.onNodeWithTag("mentalHealth.item.0.option.2").performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForTag("mentalHealth.item.1.text")
        compose.waitForIdle()
        assertEquals(listOf(1) + List(6) { -1 }, world.container.mentalHealthStore.answers)
        assertTrue(compose.onAllNodesWithTag("mentalHealth.item.2.text").fetchSemanticsNodes().isEmpty())
    }

    /** On a tablet nothing opens a telephone number. The page with the numbers must outlive the tap. */
    @Test
    fun `a number nothing can call leaves the page as it is`() {
        world.crisis = """{"emergencyNumber":"911","resources":[{"id":"lifeline988","contacts":["988"]}]}"""
        val nothingOpens = object : UriHandler {
            override fun openUri(uri: String): Unit = throw IllegalArgumentException("Can't open $uri.")
        }
        show { CompositionLocalProvider(LocalUriHandler provides nothingOpens) { WellbeingStack(world.container, WellbeingRoute.mentalWellbeing) } }
        compose.answer(MentalHealthInstrument.phq9, List(8) { 0 } + 3)
        compose.tap("mentalHealth.submit")
        compose.waitForTag("mentalHealth.crisisCard")
        compose.onNode(hasText("988")).performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("mentalHealth.crisisCard").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `a server without the questions opens the browser instead`() {
        var opened = 0
        val quiet = WellbeingWorld(handsOutQuestions = false)
        show { WellbeingStack(quiet.container, WellbeingRoute.mentalWellbeing, onFillInBrowser = { opened += 1 }) }
        compose.tap("mentalHealth.choose.phq9")
        assertEquals(1, opened)
        assertEquals(MentalHealthStore.Phase.choose, quiet.container.mentalHealthStore.phase)
        assertTrue(quiet.asked.none { "wording" in it.path })
        quiet.close()
    }

    private fun leaveAndReturn() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
    }

    @Test
    fun `back from the browser the server says what was filled in there`() {
        val quiet = WellbeingWorld(handsOutQuestions = false)
        fun asked() = quiet.asked.count { it.path.startsWith("/api/mental-health/assessments") }
        show { WellbeingStack(quiet.container, WellbeingRoute.mentalWellbeing) }
        compose.waitForTag("mentalHealth.history.phq9")
        val before = asked()
        // A look at another app is no check-in.
        leaveAndReturn()
        assertEquals(before, asked())
        compose.tap("mentalHealth.choose.phq9")
        leaveAndReturn()
        compose.waitFor { asked() == before + 1 }
        leaveAndReturn()
        assertEquals(before + 1, asked())
        quiet.close()
    }

    /** `VStack(spacing: 12)` with a header that takes 8 of the 16 back it knows of the page. */
    @Test
    fun `the first questionnaire stands right under its heading`() {
        show { WellbeingStack(world.container, WellbeingRoute.mentalWellbeing) }
        compose.waitForTag("mentalHealth.card.phq9")
        val heading = compose.onNode(hasText(localized("mentalHealth.choosePrompt"))).fetchSemanticsNode().boundsInRoot.bottom
        val name = compose.onNodeWithTag("mentalHealth.card.phq9").fetchSemanticsNode().boundsInRoot.top
        with(compose.density) { assertEquals(4f, (name - heading).toDp().value - HLLayout.cardInset.value, 1f) }
    }

    @Test
    fun `the English original fades in over the translation`() {
        Locale.setDefault(Locale.GERMANY)
        show { WellbeingStack(world.container, WellbeingRoute.mentalWellbeing) }
        compose.answer(MentalHealthInstrument.sci, emptyList())
        compose.waitForTag("mentalHealth.item.0.text")
        compose.onNodeWithTag("mentalHealth.wording.toggle").performScrollTo()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("mentalHealth.wording.toggle").performClick()
        compose.mainClock.advanceTimeBy(100)
        assertEquals(2, compose.onAllNodesWithTag("mentalHealth.item.0.text").fetchSemanticsNodes().size)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(1, compose.onAllNodesWithTag("mentalHealth.item.0.text").fetchSemanticsNodes().size)
        assertTrue(world.container.mentalHealthStore.showsEnglishOriginal)
    }

    @Test
    fun `a tag made on the page over the sheet can be chosen when that page is gone`() {
        val management = world.container.moodTagManagementStore
        with(world.container) { show { Sheet(true, onDismiss = {}) { MoodScreen(moodStore, moodTagCatalogStore, moodTagManagementStore) } } }
        compose.waitForTag("mood.face.4")
        compose.waitFor { !world.container.moodStore.isLoading }
        compose.tap("mood.face.4")
        compose.tap("mood.annotate.manageTags")
        compose.waitFor { management.didLoad }
        compose.runOnIdle { Task { management.createCustom(label = "Angeln", icon = "Tag", categoryKey = "custom") } }
        compose.waitFor { management.customTags.any { it.localizedLabel == "Angeln" } }
        compose.onNodeWithTag("BackButton").performClick()
        val tile = hasContentDescription(localized("%@: %@", localized("mood.tagCategory.custom"), "Angeln"))
        compose.waitFor { compose.onAllNodes(tile).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `a mood page that could not load says so and tries again`() {
        world.mode = WellbeingWorld.Mode.broken
        show { WellbeingStack(world.container, WellbeingRoute.mood) }
        compose.waitForTag("async.list.error.retry")
        assertTrue(compose.onAllNodesWithTag("insights.mood.empty").fetchSemanticsNodes().isEmpty())
        world.mode = WellbeingWorld.Mode.filled
        compose.tap("async.list.error.retry")
        compose.waitForTag("insights.mood.showAll")
    }

    @Test
    fun `a day of the calendar opens with what is noted, and saves the whole of it`() {
        openCycle()
        val day = checkNotNull(world.container.cycleStore.calendar).days.first { it.date == "2026-11-30" }
        compose.onNode(hasContentDescription(CycleCalendarGrid.accessibilityLabel(CycleCalendarGrid.spokenDay(day.date, isToday = true), dto = day))).performScrollTo().performClick()
        compose.waitFor { world.asked.any { it.path == "/api/cycle/day-logs?date=2026-11-30" } && world.container.cycleStore.customSymptoms.isNotEmpty() }
        compose.onNodeWithTag("hl.sheet.confirm").performClick()
        compose.waitFor { writes().isNotEmpty() }
        val saved = writes().first()
        assertEquals("PATCH /api/cycle/day-logs/day-1", "${saved.method} ${saved.path}")
        assertTrue(saved.body, """"note":"Schlecht geschlafen"""" in saved.body && """"basalBodyTempC":36.52""" in saved.body)
        assertTrue(saved.body, """"symptoms":[{"key":"cramps","severity":2},{"key":"headache"}]""" in saved.body)
    }

    /** With it the server words its messages so that nobody beside the phone learns what they are about. */
    @Test
    fun `the discreet notifications are a wish to the server`() {
        openCycle()
        compose.onNodeWithTag("cycle.home.advancedSettings").performClick()
        compose.waitFor { compose.onAllNodes(hasText(localized("cycle.settings.discreetNotifications.label"))).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasText(localized("cycle.settings.discreetNotifications.label"))).onFirst().performScrollTo().performClick()
        compose.onNodeWithTag("hl.sheet.confirm").performClick()
        compose.waitFor { writes().isNotEmpty() }
        assertEquals("PATCH /api/auth/me/cycle-prefs", "${writes().single().method} ${writes().single().path}")
        assertTrue(writes().single().body, """"discreetNotifications":false""" in writes().single().body)
    }

    @Test
    fun `an account without the cycle asks nothing more of it`() {
        world.mode = WellbeingWorld.Mode.cycleOff
        show { WellbeingStack(world.container, WellbeingRoute.cycle) }
        compose.waitFor { world.container.cycleStore.isDisabled }
        assertTrue(compose.onAllNodesWithTag("cycle.home.advancedSettings").fetchSemanticsNodes().isEmpty())
    }
}

/** An empty activity to draw in, so no module needs a test manifest. */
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
