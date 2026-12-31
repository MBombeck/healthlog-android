package dev.healthlog.android.screens.mentalhealth

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.screens.WellbeingCapture
import dev.healthlog.android.screens.WellbeingStack
import dev.healthlog.android.screens.WellbeingWorld
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.screens.waitForText
import dev.healthlog.android.stores.WellbeingRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.localized
import org.junit.Test

/** Answers a check-in with [values], question by question, from the page before it. */
internal fun ComposeContentTestRule.answer(instrument: MentalHealthInstrument, values: List<Int>) {
    tap("mentalHealth.choose.${instrument.keySegment}")
    tap("mentalHealth.intro.continue")
    values.forEachIndexed { index, value -> tap("mentalHealth.item.$index.option.$value") }
}

/** The self-checks from the choice to the result, with invented questions. */
class MentalWellbeingCapture(variant: CaptureVariant) : WellbeingCapture(variant) {
    private val phq9 = MentalHealthInstrument.phq9

    private fun page(name: String, world: WellbeingWorld = WellbeingWorld(), before: ComposeContentTestRule.(WellbeingWorld) -> Unit) =
        screen(name, world, content = { WellbeingStack(it.container, WellbeingRoute.mentalWellbeing) }) { shown ->
            waitFor { !shown.container.mentalHealthStore.isLoading }
            before(shown)
        }

    @Test
    fun choose() = page("16-mental-choose") { waitForTag("mentalHealth.history.phq9") }

    @Test
    fun chooseFirst() = page("16-mental-choose-first", WellbeingWorld(WellbeingWorld.Mode.empty)) { waitForTag("mentalHealth.choose.phq9") }

    @Test
    fun chooseLoading() = screen(
        "16-mental-choose-loading", WellbeingWorld().apply { mode = WellbeingWorld.Mode.silent }, content = { WellbeingStack(it.container, WellbeingRoute.mentalWellbeing) },
    ) { shown -> waitFor { shown.container.mentalHealthStore.isLoading } }

    /** A server that keeps its questions to itself: the check-in is in the browser. */
    @Test
    fun chooseInBrowser() = page("16-mental-choose-browser", WellbeingWorld(handsOutQuestions = false)) { waitForTag("mentalHealth.choose.phq9") }

    @Test
    fun chooseError() = page("16-mental-choose-error", WellbeingWorld(WellbeingWorld.Mode.broken)) { world -> waitFor { world.container.mentalHealthStore.lastError != null } }

    @Test
    fun intro() = page("16-mental-intro") {
        tap("mentalHealth.choose.phq9")
        waitForTag("mentalHealth.intro.stem")
    }

    @Test
    fun introUnvalidated() = page("16w-sci-intro") {
        tap("mentalHealth.choose.sci")
        waitForTag("mentalHealth.wording.unvalidatedNote")
    }

    @Test
    fun wordingUnreachable() = page("16-mental-intro-error") { world ->
        waitForTag("mentalHealth.choose.phq9")
        world.mode = WellbeingWorld.Mode.broken
        tap("mentalHealth.choose.phq9")
        waitForTag("async.list.error.retry")
    }

    @Test
    fun form() = page("16-mental-form") {
        answer(phq9, listOf(1, 2))
        waitForTag("mentalHealth.item.2.text")
    }

    @Test
    fun formStem() = page("16w-sci-form") {
        answer(MentalHealthInstrument.sci, listOf(3))
        waitForTag("mentalHealth.item.1.stem")
    }

    @Test
    fun formFunctional() = page("16-mental-form-functional") {
        answer(phq9, List(9) { 1 })
        waitForTag("mentalHealth.submit")
    }

    /** The cross asks before answers are lost. */
    @Test
    fun abort() = page("16-mental-abort") {
        answer(phq9, listOf(1, 2))
        waitForTag("mentalHealth.item.2.text")
        onNodeWithTag("mentalHealth.abort").performClick()
        waitForText(localized("mentalHealth.abort.confirm.title"))
    }

    /** The ninth question was answered: where help is stands above everything. */
    @Test
    fun resultWithHelp() = page("16-mental-result") {
        answer(phq9, List(9) { 1 })
        tap("mentalHealth.submit")
        waitForTag("mentalHealth.crisisCard")
    }

    @Test
    fun resultWithHelpEnd() = page("16-mental-result-end") {
        answer(phq9, List(9) { 1 })
        tap("mentalHealth.submit")
        waitForTag("mentalHealth.result.history")
        settle()
        onNodeWithTag("mentalHealth.result.history").performScrollTo()
    }

    @Test
    fun result() = page("16w-who5-result") {
        answer(MentalHealthInstrument.who5, listOf(2, 2, 1, 3, 2))
        tap("mentalHealth.submit")
        waitForTag("mentalHealth.result.disclaimer")
    }

    @Test
    fun history() = page("16-mental-history") { world ->
        tap("mentalHealth.history.phq9")
        waitForTag("mentalHealth.history.page")
        waitFor { !world.container.mentalHealthStore.isDetailLoading }
    }

    @Test
    fun historyHelp() = page("16-mental-history-help") { world ->
        tap("mentalHealth.history.phq9")
        waitFor { !world.container.mentalHealthStore.isDetailLoading }
        tap("mentalHealth.history.resources")
    }
}
