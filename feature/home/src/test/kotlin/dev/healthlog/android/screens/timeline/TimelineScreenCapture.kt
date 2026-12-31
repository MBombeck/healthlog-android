package dev.healthlog.android.screens.timeline

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import dev.healthlog.android.screens.HomeCapture
import dev.healthlog.android.screens.HomeWorld
import dev.healthlog.android.screens.TimelineStack
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.screens.waitForText
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Test

/** The timeline in its states. The time is Monday, 30 November 2026, 10:41. */
class TimelineScreenCapture(variant: CaptureVariant) : HomeCapture(variant) {
    private fun page(name: String, world: HomeWorld = HomeWorld(), before: ComposeContentTestRule.(HomeWorld) -> Unit = {}) =
        screen(name, world, content = { TimelineStack(it.container) }) { shown -> before(shown) }

    @Test
    fun year() = page("timeline-year") { waitForTag("timeline.board") }

    @Test
    fun gaps() = page("timeline-gaps") {
        waitForTag("timeline.board")
        tap("timeline.gaps")
        onNodeWithTag("timeline.gaps.seizuresEmpty").performScrollTo()
        settle()
    }

    @Test
    fun empty() = page("timeline-empty", HomeWorld(HomeWorld.Mode.empty)) { waitFor { it.asked.any { call -> call.path.startsWith("/api/timeline?") } } }

    @Test
    fun loading() = page("timeline-loading", HomeWorld(HomeWorld.Mode.silent))

    @Test
    fun error() = page("timeline-error", HomeWorld(HomeWorld.Mode.broken)) { waitForText(localized("timeline.failed.title")) }

    @Test
    fun off() = page("timeline-off", HomeWorld().apply { container.moduleGate.apply(mapOf("timeline" to false)) }) { waitForTag("timeline.moduleOff.action") }

    @Test
    fun lifeEvent() = page("timeline-life-event") {
        waitForTag("timeline.board")
        onNodeWithTag("timeline.addLifeEvent").performClick()
        waitForTag("lifeEvents.sheet")
        settle()
    }

    /** The limit counts what a person sees as one character, and never cuts one in half. */
    @Test
    fun lifeEventLimit() = page("timeline-life-event-limit") {
        waitForTag("timeline.board")
        onNodeWithTag("timeline.addLifeEvent").performClick()
        waitForTag("lifeEvents.field.title")
        val couple = "\uD83D\uDC69\u200D\u2764\uFE0F\u200D\uD83D\uDC69"
        onNodeWithTag("lifeEvents.field.title").performTextInput(couple.repeat(130))
        waitForIdle()
        assertEquals(couple.repeat(120), onNodeWithTag("lifeEvents.field.title").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        settle()
    }

    /** The board alone, across the whole screen. */
    @Test
    fun fullChart() = page("timeline-full-chart") {
        waitForTag("timeline.board")
        onNodeWithTag("timeline.fullChart.open").performClick()
        waitForTag("timeline.fullChart")
        settle()
    }

    /** A chosen stretch, with its name over the chart. */
    @Test
    fun fullChartPeriod() = page("timeline-full-chart-period") {
        waitForTag("timeline.board")
        previous("timeline.summary.title")
        onNodeWithTag("timeline.fullChart.open").performClick()
        waitForTag("timeline.fullChart.period")
        settle()
    }

    /** Back to the stretch with a life event of one's own. */
    private fun ComposeContentTestRule.goToLifeEvent() {
        waitForTag("timeline.board")
        repeat(12) { if (onAllNodesWithTag("timeline.summary.lifeEvent").fetchSemanticsNodes().isEmpty()) previous("timeline.summary.title") }
        waitForTag("timeline.summary.lifeEvent")
    }

    private fun ComposeContentTestRule.previous(tag: String) {
        waitForTag(tag)
        val step = onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == localized("hl.stepper.previous") }
        runOnIdle { step.action() }
        waitForIdle()
    }

    @Test
    fun summary() = page("timeline-summary", HomeWorld(isFull = true)) {
        goToLifeEvent()
        onNodeWithTag("timeline.summary.lifeEvent").performScrollTo()
        settle()
    }

    /** An event that is there already can be taken away. */
    @Test
    fun lifeEventStored() = page("timeline-life-event-stored", HomeWorld(isFull = true)) {
        goToLifeEvent()
        onNodeWithTag("timeline.summary.lifeEvent").performScrollTo().performClick()
        waitForTag("lifeEvents.delete")
        settle()
        onNodeWithTag("lifeEvents.delete").performScrollTo()
        settle()
    }

    @Test
    fun choices() = page("timeline-choices") {
        waitForTag("timeline.board")
        onNodeWithTag("timeline.choices").performClick()
        settle()
    }
}
