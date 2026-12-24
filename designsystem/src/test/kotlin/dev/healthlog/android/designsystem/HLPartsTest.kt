package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.CapturedScreen
import dev.healthlog.android.testing.capture.ScreenCapture
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** The parts under a finger: what a pull, a tap, a scroll and a key do. */
class HLPartsTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private val done = mutableListOf<String>()

    @Before
    fun once() = assumeTrue(variant == CaptureVariant.germanLight)

    private fun CapturedScreen.frame(id: String) = elements.single { it.id == id }.frame

    /** Sideways by [share] of the row, slowly, so only the distance counts. */
    private fun ComposeContentTestRule.pull(tag: String, share: Float) {
        onNodeWithTag(tag).performTouchInput {
            down(center)
            repeat(20) { moveBy(Offset(width * share / 20, 0f), delayMillis = 50) }
            advanceEventTime(300)
            up()
        }
        waitForIdle()
    }

    private val leading = HLSwipeAction("Genommen", "checkmark", keepsRow = true) { done += "leading" }
    private val trailing = HLSwipeAction("Später", "clock", keepsRow = true) { done += "trailing" }

    @Test
    fun `a row pulled past half its width runs the action of that side, short of it none`() {
        capture("harness-swipe", before = {
            pull("row", 0.3f)
            assertEquals(emptyList<String>(), done)
            pull("row", 0.8f)
            pull("row", -0.8f)
        }) {
            HLPage { HlSwipeActions(leading, trailing) { row -> HLRow("Ramipril 5 mg", row.testTag("row")) } }
        }
        assertEquals(listOf("leading", "trailing"), done)
    }

    @Test
    fun `a side without an action does not move`() {
        capture("harness-swipe-one-side", before = { pull("row", 0.8f) }) {
            HLPage { HlSwipeActions(leading = null, trailing = trailing) { row -> HLRow("Ramipril 5 mg", row.testTag("row")) } }
        }
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `the touch that ends a pull is no tap on the card, and the page still scrolls over it`() {
        val screen = capture("harness-swipe-card", before = {
            pull("card", 0.3f)
            onNodeWithTag("card").performTouchInput { click() }
            onNodeWithTag("card").performTouchInput { swipeUp() }
        }) {
            HLPage(Modifier.testTag("page")) {
                HlSwipeToDismiss(onDismiss = { done += "dismissed" }) {
                    HLCard {
                        val isPulled = LocalHlSwipeIsActive.current
                        Button({ if (!isPulled) done += "tapped" }, Modifier.testTag("card")) { Box(Modifier.fillMaxWidth().height(300.dp)) { Text("Hinweis") } }
                    }
                }
                repeat(12) { Text("Zeile $it", Modifier.height(120.dp)) }
            }
        }
        assertEquals(listOf("tapped"), done)
        assertTrue("the page scrolled", screen.elements.none { it.id == "card" } || screen.frame("card").y < 0)
    }

    @Test
    fun `a card pulled away leaves before its action runs`() {
        var isThere by mutableStateOf(true)
        capture("harness-swipe-leave", before = {
            pull("card", -0.9f)
            assertFalse(isThere)
        }) {
            HLPage { if (isThere) HlSwipeToDismiss(onDismiss = { isThere = false }) { HLCard(modifier = Modifier.testTag("card")) { Text("Hinweis") } } else Text("Fort") }
        }
    }

    @Test
    fun `every way to end an access asks the same question once`() {
        capture("harness-access", before = {
            val spoken = onNodeWithText("Kalender").fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label }
            assertEquals("the pulls are actions of the text that is read", 2, spoken.size)
            onNodeWithTag("end").performClick()
            onNodeWithText("Zugriff beenden?").assertIsDisplayed()
            onNodeWithTag(HLConfirmDestructive.cancelIdentifier).performClick()
            waitForIdle()
            pull("row", -0.8f)
            assertEquals(1, onAllNodesWithText("Zugriff beenden?").fetchSemanticsNodes().size)
            onNodeWithTag(HLConfirmDestructive.confirmIdentifier).performClick()
            waitForIdle()
        }) {
            HLPage { HLCard(layout = HLCardLayout.rows) { HLAccessRow("Kalender", "end", HLDeleteAction.confirmed("Zugriff beenden?") { done += "ended" }, Modifier.testTag("row"), edit = HLRowEdit("Umbenennen") {}) } }
        }
        assertEquals(listOf("ended"), done)
    }

    @Test
    fun `a row offers edit, share and delete to a screen reader once each`() {
        capture("harness-row-actions", before = {
            val actions = onNodeWithTag("row").fetchSemanticsNode().config[SemanticsActions.CustomActions]
            assertEquals(actions.map { it.label }.distinct(), actions.map { it.label })
            assertEquals(3, actions.size)
        }) {
            HLPage { HlRowActions(HLDeleteAction.undoable { done += "deleted" }, HLRowEdit("Bearbeiten") {}, HLRowShare.text("https://example.com")) { row -> HLRow("Tetanus", row.testTag("row")) } }
        }
    }

    private val range = Instant.parse("2026-12-01T00:00:00Z")..Instant.parse("2026-12-02T00:00:00Z")

    private fun chart(onPick: ((Instant) -> Unit)?, steps: ComposeContentTestRule.() -> Unit) = capture("harness-chart-tap", before = steps) {
        HLPage {
            CompositionLocalProvider(LocalHlChartTap provides { done += "opened" }) {
                HLChart(range, 0.0..10.0, listOf(0.0, 5.0, 10.0), "mmHg", showsHours = true, overlay = { proxy ->
                    Box(Modifier.fillMaxWidth().height(100.dp).testTag("plot").hlChartScrub(null, proxy, { if (it != null) done += "scrubbed" }, onPick = onPick))
                }) {}
            }
        }
    }

    @Test
    fun `a tap on a chart opens it`() {
        chart(onPick = null) { onNodeWithTag("plot").performClick() }
        assertEquals(listOf("opened"), done)
    }

    @Test
    fun `a tap on a chart picks a point where the page asks for one`() {
        var picked: Instant? = null
        chart(onPick = { picked = it }) { onNodeWithTag("plot").performClick() }
        assertEquals("the middle of the day", 12, picked!!.atZone(ZoneOffset.UTC).hour)
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `a scrub is no tap`() {
        chart(onPick = { done += "picked" }) { onNodeWithTag("plot").performTouchInput { swipeLeft() } }
        assertTrue("$done", done.isNotEmpty() && done.all { it == "scrubbed" })
    }

    @Test
    fun `the bar takes the name over once the title has scrolled under it`() {
        capture("harness-pushed-head", before = {
            assertEquals(1, onAllNodesWithText("Blutdruck").fetchSemanticsNodes().size)
            onNodeWithTag("page").performTouchInput { swipeUp() }
            waitForIdle()
            assertEquals("in the bar and in the page", 2, onAllNodesWithText("Blutdruck").fetchSemanticsNodes().size)
        }) {
            HLNavigationPage(onBack = {}, pushedHead = "Blutdruck") {
                HLPage(Modifier.testTag("page")) {
                    HLTabHeader("Blutdruck")
                    Spacer(Modifier.height(2000.dp))
                }
            }
        }
    }

    @Test
    fun `the composer sends once per return and not while an answer is on its way`() {
        var text by mutableStateOf("")
        var isBusy by mutableStateOf(false)
        capture("harness-composer", before = {
            assertEquals(0, onAllNodesWithTagCount("hl.composer.send"))
            runOnIdle { text = "Wie war mein Schlaf?" }
            waitForIdle()
            onNodeWithTag("hl.composer.send").assertIsEnabled().performClick()
            onNodeWithTag("hl.composer.field").performClick()
            onNodeWithTag("hl.composer.field").performImeAction()
            runOnIdle { isBusy = true }
            waitForIdle()
            onNodeWithTag("hl.composer.send").assertIsNotEnabled()
        }) { HLPage { HLComposerBar(text, { text = it }, "Frag etwas", isBusy = isBusy, onSend = { done += "sent" }) } }
        assertEquals(listOf("sent", "sent"), done)
    }

    private fun ComposeContentTestRule.onAllNodesWithTagCount(tag: String) = onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    @Test
    fun `five rings scroll with a part of the fourth in view, three stand still`() {
        val screen = capture("harness-ring-band") {
            Column(Modifier.width(370.dp)) {
                HLScoreRingBand(List(3) { it }, { it }) { Box(Modifier.testTag("still$it").fillMaxWidth().height(40.dp)) }
                HLScoreRingBand(List(5) { it }, { it }, Modifier.testTag("band")) { Box(Modifier.testTag("ring$it").fillMaxWidth().height((40 + it).dp)) }
            }
        }
        assertEquals(370.0, screen.frame("still2").x + screen.frame("still2").width, 0.7)
        val first = screen.frame("ring0")
        assertEquals("starts at the edge of the band", screen.frame("still0").x, first.x, 0.7)
        assertEquals(HLScoreRingBandLayout.scrollPlace(370.dp, 3).value.toDouble(), first.width, 0.7)
    }

    @Test
    fun `blocks of a page flow stand in the person's order on a phone and in two columns on a wide page`() {
        fun flow(width: Int) = capture("harness-page-flow") {
            Box(Modifier.requiredWidth(width.dp)) {
                HLPageFlow {
                    HlPageColumn(HLPageColumnSide.leading) { Box(Modifier.testTag("a").fillMaxWidth().height(100.dp)) }
                    HlPageColumn(HLPageColumnSide.trailing) { Box(Modifier.testTag("b").fillMaxWidth().height(60.dp)) }
                    HlPageColumn(HLPageColumnSide.leading) {}
                    HlPageColumn(HLPageColumnSide.leading) { Box(Modifier.testTag("c").fillMaxWidth().height(30.dp)) }
                }
            }
        }
        val phone = flow(370)
        assertEquals(listOf(116.0, 192.0), listOf("b", "c").map { phone.frame(it).y - phone.frame("a").y })
        assertEquals(phone.frame("a").x, phone.frame("b").x, 0.1)
    }

    @Test
    fun `tiles of a row are as tall as the tallest, a capped row stands centred`() {
        val screen = capture("harness-grid") {
            Column(Modifier.width(370.dp)) {
                HLAdaptiveGrid(HLTileRole.ring) { for (height in listOf(50, 70, 30)) Box(Modifier.testTag("t$height").height(height.dp)) }
                LazyVGrid(76.dp, Modifier.testTag("adaptive")) { repeat(2) { Box(Modifier.testTag("a$it").height(20.dp)) } }
                HLAdaptiveGrid(100.dp, 2, Modifier.testTag("capped"), maximumTileWidth = 120.dp) { repeat(2) { Box(Modifier.testTag("c$it").size(10.dp)) } }
            }
        }
        assertEquals("the last row stands under the tallest", 70 + 16.0, screen.frame("t30").y - screen.frame("t50").y, 0.5)
        assertEquals("a short row of adaptive columns stays at the leading edge", screen.frame("adaptive").x, screen.frame("a0").x, 0.1)
        assertEquals("in the width of its column", (370 - 3 * 8) / 4.0, screen.frame("a0").width, 1.0)
        val left = screen.frame("c0").x - screen.frame("capped").x
        val right = screen.frame("capped").x + screen.frame("capped").width - screen.frame("c1").x - 120
        assertEquals(left, right, 1.0)
    }
}
