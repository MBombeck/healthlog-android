package dev.healthlog.android.screens.timeline

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.IntSize
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.screens.HomeCapture
import dev.healthlog.android.screens.HomeWorld
import dev.healthlog.android.screens.TimelineStack
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The timeline on a phone that is held across. */
class TimelineAcrossCapture(variant: CaptureVariant) : HomeCapture(variant, across) {
    @Test
    fun page() = screen("timeline-across", HomeWorld(), content = { TimelineStack(it.container) }) {
        waitForTag("timeline.board")
        settle()
    }

    /** The board takes the whole screen, not the width of a sheet. */
    @Test
    fun fullChart() = screen("timeline-full-chart-across", HomeWorld(), content = { TimelineStack(it.container) }) {
        waitForTag("timeline.board")
        onNodeWithTag("timeline.fullChart.open").performClick()
        waitForTag("timeline.fullChart")
        settle()
        val board = onNodeWithTag("timeline.fullChart").fetchSemanticsNode()
        val width = with(board.layoutInfo.density) { board.size.width.toDp().value }
        assertTrue("$width of ${across.width}", width > across.width * 0.9)
    }

    /** The page that asks to turn the phone, on a phone that is turned. */
    @Test
    fun cover() = screen("timeline-across-cover", HomeWorld(), content = { world ->
        val services = remember { TimelineServices.of(world.container) }
        val store = remember { services.makeStore() }
        LaunchedEffect(Unit) { store.load(true) }
        Sheet(true, {}) { TimelineAcrossCover(services, store, isSwitchingOn = false, switchOn = {}, openGap = {}) }
    }) {
        waitForTag("timeline.board")
        settle()
        assertEquals("it is held across already", 0, onAllNodesWithText(localized("timeline.rotateHint")).fetchSemanticsNodes().size)
    }

    private companion object {
        val across = IntSize(CaptureVariant.HEIGHT, CaptureVariant.WIDTH)
    }
}
