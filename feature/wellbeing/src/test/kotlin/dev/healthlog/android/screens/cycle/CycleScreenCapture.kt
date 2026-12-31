package dev.healthlog.android.screens.cycle

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.healthlog.android.models.cycle.CycleCalendarWindow
import dev.healthlog.android.models.cycle.CyclePeriodAction
import dev.healthlog.android.models.cycle.CyclePeriodRequest
import dev.healthlog.android.models.cycle.CyclePredictionProvenance
import dev.healthlog.android.screens.WellbeingCapture
import dev.healthlog.android.screens.WellbeingStack
import dev.healthlog.android.screens.WellbeingWorld
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.screens.waitForText
import dev.healthlog.android.stores.WellbeingRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import java.time.Instant
import org.junit.Test

/** The page of the cycle in its states, the sheet of a day and the settings. */
class CycleScreenCapture(variant: CaptureVariant) : WellbeingCapture(variant) {
    private fun page(name: String, world: WellbeingWorld = WellbeingWorld(), before: ComposeContentTestRule.(WellbeingWorld) -> Unit = {}) =
        screen(name, world, content = { WellbeingStack(it.container, WellbeingRoute.cycle) }) { shown ->
            val store = shown.container.cycleStore
            waitFor { !store.isLoading && (store.calendar != null || store.lastError != null || store.isDisabled) }
            before(shown)
        }

    private fun ComposeContentTestRule.openDay(world: WellbeingWorld) {
        val day = checkNotNull(world.container.cycleStore.calendar).days.first { it.date == "2026-11-30" }
        onNode(hasContentDescription(CycleCalendarGrid.accessibilityLabel(day.date, isToday = true, dto = day))).performScrollTo().performClick()
        waitFor { onAllNodes(hasText(localized("cycle.capture.flow.header"))).fetchSemanticsNodes().isNotEmpty() && !world.container.cycleStore.isLoadingCustomSymptoms }
        settle()
    }

    private fun ComposeContentTestRule.scrollTo(text: String) {
        onAllNodes(hasText(localized(text))).onFirst().performScrollTo()
    }

    @Test
    fun home() = page("16-cycle-home")

    @Test
    fun charts() = page("16-cycle-charts") { onNodeWithTag("cycle.upcoming").performScrollTo() }

    /** One bar in the middle, and no hour under it. */
    @Test
    fun oneCycle() = page("16-cycle-one", WellbeingWorld().apply { knownCycles = 2 }) {
        scrollTo("cycle.history.title")
        onAllNodes(hasText(":00", substring = true)).assertCountEquals(0)
    }

    @Test
    fun calendar() = page("16-cycle-calendar") { scrollTo("cycle.calendar.title") }

    @Test
    fun end() = page("16-cycle-end") { world ->
        waitFor { world.container.cycleStore.insights != null }
        scrollTo("cycle.explain.follicular.headline")
    }

    @Test
    fun late() = page("16-cycle-late", WellbeingWorld().apply { cycleState = "OVERDUE" })

    @Test
    fun learning() = page("16-cycle-learning", WellbeingWorld(WellbeingWorld.Mode.empty))

    @Test
    fun error() = page("16-cycle-error", WellbeingWorld(WellbeingWorld.Mode.broken))

    @Test
    fun off() = page("16-cycle-off", WellbeingWorld(WellbeingWorld.Mode.cycleOff))

    /** The connection went after the first answer: the stored word stands, with its age. */
    @Test
    fun offline() = page("16-cycle-offline") { world ->
        val store = world.container.cycleStore
        // What was read is stored first.
        settle()
        world.mode = WellbeingWorld.Mode.broken
        // Months nobody read before, so no stored answer stands in.
        val spring = CycleCalendarWindow.covering(month = Instant.parse("2026-03-10T12:00:00Z"), timeZone = HLClock.zone())
        runOnIdle { Task { store.load(window = spring) } }
        waitFor { store.verdictIsRestored && store.predictionProvenance == CyclePredictionProvenance.onDevice }
    }

    @Test
    fun day() = page("16-cycle-capture") { openDay(it) }

    @Test
    fun dayEnd() = page("16-cycle-capture-end") {
        openDay(it)
        scrollTo("cycle.capture.note.header")
    }

    @Test
    fun dayOwnSymptoms() = page("16-cycle-capture-custom") {
        openDay(it)
        scrollTo("cycle.capture.fertility.header")
    }

    @Test
    fun ownSymptom() = page("16-cycle-own-symptom") {
        openDay(it)
        scrollTo("cycle.custom.create.button")
        onAllNodes(hasText(localized("cycle.custom.create.button"))).onFirst().performClick()
        waitForText(localized("cycle.custom.create.title"))
    }

    /** Two starts close together became one; the line over the calendar says which. */
    @Test
    fun mergedStart() = page("16-cycle-merged", WellbeingWorld().apply { absorbedStart = "2026-11-19" }) { world ->
        val store = world.container.cycleStore
        val start = CyclePeriodRequest(CyclePeriodAction.start, date = "2026-11-30", loggedAt = "2026-11-30T08:41:00Z", externalId = "cycle-period:start:2026-11-30")
        runOnIdle { Task { store.setPeriod(start) } }
        waitForTag("cycle.startNotice")
        settle()
        onNodeWithTag("cycle.startNotice").performScrollTo()
    }

    @Test
    fun settings() = page("16-cycle-settings") {
        onNodeWithTag("cycle.home.advancedSettings").performClick()
        waitFor { onAllNodes(hasText(localized("cycle.settings.goal.header"))).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun info() = page("16-cycle-info") {
        onNodeWithTag("cycle.info").performClick()
        waitForIdle()
    }
}
