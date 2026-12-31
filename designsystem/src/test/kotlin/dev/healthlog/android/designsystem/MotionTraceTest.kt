package dev.healthlog.android.designsystem

import android.graphics.Canvas
import android.view.View
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.core.graphics.alpha
import androidx.core.graphics.createBitmap
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import kotlin.math.abs
import kotlin.math.exp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** The motions frame by frame: against the values of SwiftUI, and with a finger in between. */
class MotionTraceTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private val pixelsPerDp = 3f

    @Before
    fun once() = assumeTrue(variant == CaptureVariant.germanLight)

    // MARK: Press

    private fun press(style: HLPressableButtonStyle, pressed: Float, name: String) {
        val down = mutableListOf<Float>()
        val up = mutableListOf<Float>()
        capture("motion-$name", before = {
            val surface = coordinates("surface")
            frameByFrame {
                touch("surface") { down(center) }
                down += record(20) { surface.scale() }
                touch("surface") { up() }
                up += record(50) { surface.scale() }
            }
        }) { Button({}, style = style) { Box(Modifier.testTag("surface").size(370.dp, 60.dp)) } }

        val way = 1.0 - pressed
        val release = SwiftMotion.curve("$name.release")
        assertFollows(down, atRest = 1f, tolerance = way * 0.02) { 1 - way * SwiftMotion.curve("$name.press")(it) }
        assertFollows(up, atRest = pressed, tolerance = way * 0.02) { pressed + way * release(it) }
        assertTrue("comes up past its rest: ${up.max()}", up.max() > 1 + way * 0.015)
        assertEquals(1f, up.last(), 0f)
    }

    @Test
    fun `a row comes back past its rest and settles, without a jump`() = press(HLPressableButtonStyle(HLPressableButtonStyle.Hover.highlight), 0.97f, "row")

    @Test
    fun `a card comes back more slowly, without a jump`() =
        press(HLPressableButtonStyle(HLPressableButtonStyle.Hover.lift), HLPressableButtonStyle.cardPressedScale, "card")

    // MARK: Sheet

    private var isShown by mutableStateOf(false)
    private var dismissals = 0
    private val standing = CaptureVariant.TOP_INSET * pixelsPerDp
    private val closed = CaptureVariant.HEIGHT * pixelsPerDp

    /** Runs [gesture] on a page with a sheet that is not shown yet. */
    private fun sheet(name: String, gesture: ComposeContentTestRule.() -> Unit) = capture("motion-$name", before = gesture) {
        Text("Seite")
        Sheet(isShown, {
            dismissals += 1
            isShown = false
        }) { HLSheetScaffold("Titel", Modifier.testTag("sheet")) { Text("Inhalt") } }
    }

    private fun ComposeContentTestRule.present() {
        runOnUiThread { isShown = true }
        waitForIdle()
    }

    /** Pulls the standing sheet down at [speed] dp a second and lets go. Returns where it was then. */
    private fun ComposeContentTestRule.throwDown(speed: Int): Float {
        touch("sheet") { down(Offset(centerX, 20.dp.toPx())) }
        record(1) {}
        drag("sheet", frames = 8, step = speed * FRAME / 1000f)
        val released = y("sheet")
        touch("sheet") { up() }
        return released
    }

    @Test
    fun `a rising sheet stands still under the finger and follows it`() {
        sheet("sheet-caught") {
            frameByFrame {
                present()
                val rising = record(12) { onAllNodesWithTag("sheet").fetchSemanticsNodes().firstOrNull()?.layoutInfo?.coordinates?.positionInRoot()?.y ?: closed }
                assertTrue("it is on its way: $rising", rising.last() in standing + 60f..closed - 300f)
                touch("sheet") { down(Offset(centerX, 20.dp.toPx())) }
                val held = record(10) { y("sheet") }
                assertTrue("it stands under the finger: $rising then $held", held.all { abs(it - rising.last()) < 1.5f })
                touch("sheet") { moveBy(Offset(0f, 30.dp.toPx())) }
                val moved = record(4) { y("sheet") }
                assertTrue("it follows by 90: $held then $moved", moved.all { abs(it - held.last() - 90f) < 1.5f })
                letGoAtRest("sheet")
            }
            waitForIdle()
            assertEquals(standing, y("sheet"), 1f)
        }
        assertEquals(0, dismissals)
    }

    @Test
    fun `a sheet thrown down keeps the speed of the finger`() {
        sheet("sheet-thrown") {
            present()
            frameByFrame {
                val released = throwDown(speed = 2000)
                val seen = record(12) { y("sheet") }
                val flight = SwiftMotion.flight("sheet", from = (released - closed).toDouble(), speed = 2000.0 * pixelsPerDp)
                assertFollows(seen, atRest = released, tolerance = (closed - released) * 0.03) { closed + flight(it) }
            }
            waitForIdle()
            onNodeWithTag("sheet").assertDoesNotExist()
        }
        assertEquals(1, dismissals)
    }

    @Test
    fun `a sheet thrown down can be caught and stays`() {
        sheet("sheet-thrown-caught") {
            present()
            frameByFrame {
                throwDown(speed = 1500)
                record(3) {}
                touch("sheet") { down(Offset(centerX, 20.dp.toPx())) }
                drag("sheet", frames = 12, step = -30f)
                letGoAtRest("sheet")
            }
            waitForIdle()
            assertEquals(standing, y("sheet"), 1f)
        }
        assertEquals(0, dismissals)
    }

    @Test
    fun `a sheet closed by its cross goes, also with a finger on it`() {
        sheet("sheet-crossed") {
            present()
            frameByFrame {
                onNodeWithTag(HLSheetBar.closeIdentifier).performClick()
                record(5) {}
                touch("sheet") { down(Offset(centerX, 20.dp.toPx())) }
                record(60) {}
            }
            waitForIdle()
            onNodeWithTag("sheet").assertDoesNotExist()
        }
        assertEquals(1, dismissals)
    }

    // MARK: The back gesture

    private fun ComposeContentTestRule.back(): OnBackPressedDispatcher =
        checkNotNull((onNodeWithTag("sheet").fetchSemanticsNode().root as ViewRootForTest).view.findViewTreeOnBackPressedDispatcherOwner()).onBackPressedDispatcher

    private fun swipe(progress: Float) = BackEventCompat(0f, 0f, progress, BackEventCompat.EDGE_LEFT)

    private fun ComposeContentTestRule.pullBack(back: OnBackPressedDispatcher) {
        runOnUiThread { back.dispatchOnBackStarted(swipe(0f)) }
        record(2) {}
        runOnUiThread { back.dispatchOnBackProgressed(swipe(0.6f)) }
        record(3) {}
    }

    @Test
    fun `a sheet sinks under the back gesture, comes back from it, or goes`() {
        sheet("sheet-back") {
            present()
            frameByFrame {
                val back = back()
                pullBack(back)
                assertTrue("it follows: ${y("sheet")}", y("sheet") in standing + 60f..closed / 2)
                runOnUiThread { back.dispatchOnBackCancelled() }
                record(60) {}
                assertEquals(standing, y("sheet"), 1f)
                pullBack(back)
                val from = y("sheet")
                runOnUiThread { back.onBackPressed() }
                val seen = record(6) { y("sheet") }
                assertTrue("it goes on from where it was: $from then $seen", seen.first() >= from - 1f && seen.zipWithNext().all { (a, b) -> b >= a })
            }
            waitForIdle()
            onNodeWithTag("sheet").assertDoesNotExist()
        }
        assertEquals(1, dismissals)
    }

    @Test
    fun `a cover shrinks under the back gesture and fills the screen again`() {
        capture("motion-cover-back", before = {
            frameByFrame {
                fun width() = coordinates("sheet").boundsInRoot().width
                val whole = width()
                val back = back()
                pullBack(back)
                assertTrue("it shrinks: ${width()} of $whole", width() in whole * 0.88f..whole * 0.98f)
                runOnUiThread { back.dispatchOnBackCancelled() }
                record(30) {}
                assertEquals(whole, width(), 0.5f)
            }
        }) { Sheet(true, {}) { HlSheetPresentation(HLSheetSize.Cover); Box(Modifier.fillMaxSize().testTag("sheet")) { Text("Inhalt") } } }
    }

    @Test
    fun `a sheet grows out of its button and goes back into it`() {
        fun ComposeContentTestRule.seen() = onAllNodesWithTag("sheet").fetchSemanticsNodes().firstOrNull()?.layoutInfo?.coordinates?.boundsInRoot()
        capture("motion-sheet-grows", before = {
            val button = coordinates("button").boundsInRoot()
            frameByFrame {
                onNodeWithTag("button").performClick()
                val grows = record(60) { seen() }.filterNotNull()
                assertTrue("it begins small: $grows", grows.first().width < button.width * 3)
                assertTrue("it grows: $grows", grows.map { it.width }.distinct().size > 8 && grows.zipWithNext().all { (a, b) -> b.width >= a.width - 1f })
                assertEquals("it stands where every sheet stands", standing, grows.last().top, 1f)
                onNodeWithTag(HLSheetBar.closeIdentifier).performClick()
                val goes = record(60) { seen() }
                val small = goes.filterNotNull().last()
                assertTrue("it ends at the button $button: $small", small.width < button.width * 1.5f && abs(small.center.x - button.center.x) < button.width)
                assertEquals("then it is gone", null, goes.last())
            }
        }) {
            Box(Modifier.fillMaxSize()) {
                Button({ isShown = true }, Modifier.testTag("button").hlZoomSource("info")) { Box(Modifier.size(44.dp)) }
                Sheet(isShown, { isShown = false }) {
                    HlZoomTransition("info")
                    HLSheetScaffold("Titel", Modifier.testTag("sheet")) { Text("Inhalt") }
                }
            }
        }
        assertEquals(false, isShown)
    }

    // MARK: Pages in a sheet

    private fun pages(name: String, gesture: ComposeContentTestRule.(HLSheetStack) -> Unit) {
        lateinit var stack: HLSheetStack
        capture("motion-$name", before = {
            waitForIdle()
            gesture(stack)
        }) {
            Text("Seite")
            Sheet(true, {}) {
                HLSheetScaffold("Titel", Modifier.testTag("sheet")) {
                    stack = LocalHlSheetStack.current!!
                    Text("Inhalt")
                }
            }
        }
    }

    private fun HLSheetStack.push(tag: String) = push(tag) { Box(Modifier.fillMaxSize().testTag(tag)) { Text(tag) } }

    /** Where the page starts and how much of it can be seen, or null while it is not there. */
    private fun ComposeContentTestRule.page(tag: String): Triple<Float, Float, Float>? =
        onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.layoutInfo?.coordinates?.let {
            val seen = it.boundsInRoot()
            Triple(it.positionInRoot().x, seen.width, seen.height)
        }

    @Test
    fun `a page slides into the sheet whole`() = pages("page-pushed") { stack ->
        val sheet = coordinates("sheet").size
        frameByFrame {
            runOnUiThread { stack.push("one") }
            val seen = record(40) { page("one") }.filterNotNull()
            assertTrue("it comes from the right: $seen", seen.first().first > sheet.width * 0.8f && seen.zipWithNext().all { (a, b) -> b.first <= a.first })
            assertEquals(0f, seen.last().first, 0.5f)
            for ((x, width, height) in seen) {
                assertEquals("at $x the page shows its whole left part", sheet.width - x, width, 2f)
                if (width > 0) assertEquals("at $x the page is as high as the sheet", sheet.height.toFloat(), height, 2f)
            }
        }
    }

    @Test
    fun `going back from the second page uncovers the first`() = pages("page-popped") { stack ->
        runOnUiThread { stack.push("one") }
        waitForIdle()
        frameByFrame {
            runOnUiThread { stack.push("two") }
            val below = record(40) { page("one") }
            assertTrue("the first page stays while the second slides over it: $below", below.take(12).all { it != null && it.first == 0f })
            runOnUiThread { stack.pop() }
            val seen = record(45) { page("one") to page("two") }
            val leaving = seen.mapNotNull { it.second?.first }
            assertTrue("the first page is in its place: $seen", seen.all { it.first?.first == 0f })
            assertTrue("the second leaves to the right: $leaving", leaving.size > 8 && leaving.last() > 0 && leaving.zipWithNext().all { (a, b) -> b >= a })
            assertEquals(null, seen.last().second)
        }
    }

    // MARK: Rubber band

    private lateinit var scroll: ScrollState

    private fun rubber(name: String, gesture: ComposeContentTestRule.() -> Unit) = capture("motion-rubber-$name", before = gesture) {
        scroll = rememberScrollState()
        HLPage(Modifier.testTag("page"), scrollState = scroll) {
            Column(Modifier.testTag("content").fillMaxWidth()) { repeat(30) { Text("Zeile $it", Modifier.height(100.dp)) } }
        }
    }

    /** What the finger has pulled for the content to stand [shift] past the edge. */
    private fun pulled(shift: Float): Float = closed / 0.55f * (1 / (1 - shift / closed) - 1)

    private fun ComposeContentTestRule.pull(steps: Int, by: Float) {
        touch("page") { down(Offset(centerX, 200.dp.toPx())) }
        record(1) {}
        drag("page", steps, by)
    }

    @Test
    fun `let go past the edge the page eases back`() {
        rubber("back") {
            val rest = y("content")
            frameByFrame {
                pull(steps = 12, by = 15f)
                val shift = y("content") - rest
                val from = pulled(shift)
                letGoAtRest("page")
                val seen = record(40) { y("content") - rest }
                val duration = 200 + 200 * (from / pixelsPerDp / 120).coerceAtMost(1f)
                assertFollows(seen, atRest = shift, tolerance = shift * 0.03) { time ->
                    val part = (time / duration).coerceAtMost(1f)
                    if (part == 1f) 0.0 else rubberBand((from * exp(-6.625 * part)).toFloat(), closed).toDouble()
                }
            }
        }
    }

    @Test
    fun `thrown past the edge the page swings as far as on iOS`() {
        rubber("end") {
            val rest = y("content")
            frameByFrame {
                pull(steps = 8, by = 48f)
                val shift = y("content") - rest
                touch("page") { up() }
                val seen = record(60) { y("content") - rest }
                val flight = SwiftMotion.flight("rubberBand.end", from = pulled(shift).toDouble(), speed = 3000.0 * pixelsPerDp)
                assertFollows(seen, atRest = shift, tolerance = shift * 0.03) { rubberBand(flight(it).toFloat(), closed).toDouble() }
            }
        }
    }

    @Test
    fun `thrown back into the page it scrolls on`() {
        rubber("into") {
            frameByFrame {
                pull(steps = 12, by = 15f)
                // A pause, or the way down would count into the speed.
                record(8) {}
                drag("page", frames = 3, step = -40f)
                assertEquals("the edge is still in sight", 0, scroll.value)
                touch("page") { up() }
                record(60) {}
            }
            waitForIdle()
            assertTrue("the rest of the throw scrolls the page: ${scroll.value}", scroll.value > 100 * pixelsPerDp)
        }
    }

    @Test
    fun `a page on its way back is caught by the finger`() {
        rubber("caught") {
            frameByFrame {
                pull(steps = 12, by = 15f)
                letGoAtRest("page")
                record(4) {}
                touch("page") {
                    down(Offset(centerX, 300.dp.toPx()))
                    moveBy(Offset(0f, 3.dp.toPx()))
                }
                val held = record(12) { y("content") }
                assertTrue("it stays under the finger: $held", held.all { abs(it - held.first()) < 1f })
                letGoAtRest("page")
            }
        }
    }

    // MARK: Tabs and tiles

    @Test
    fun `the page of another tab comes up in place, the first one is simply there`() {
        var tab by mutableStateOf("a")
        lateinit var view: View
        capture("motion-tab", before = {
            fun ink() = createBitmap(view.width, view.height).also { view.draw(Canvas(it)) }.getPixel(view.width / 2, view.height / 2).alpha
            assertEquals(255, ink())
            frameByFrame {
                runOnUiThread { tab = "b" }
                val shown = record(20) { ink() }
                assertTrue("it begins faint and only grows: $shown", shown.min() < 60 && shown.dropWhile { it > 60 }.zipWithNext().all { (a, b) -> b >= a })
                assertEquals(255, shown.last())
            }
        }) {
            view = LocalView.current
            TabPages(listOf("a", "b"), tab) { Box(Modifier.fillMaxSize().background(Color.Black)) }
        }
    }

    @Test
    fun `the page of a tile grows out of it, over the page it stands on`() {
        var tab by mutableStateOf("home")
        fun ComposeContentTestRule.box(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().firstOrNull()?.layoutInfo?.coordinates?.boundsInRoot()
        capture("motion-tile-grows", before = {
            val tile = coordinates("tile").boundsInRoot()
            frameByFrame {
                onNodeWithTag("tile").performClick()
                val grows = record(60) { box("insights") }.filterNotNull()
                assertTrue("it begins as wide as the tile $tile: $grows", grows.first().width < tile.width * 1.3f)
                assertTrue("and grows: $grows", grows.map { it.width }.distinct().size > 8 && grows.zipWithNext().all { (a, b) -> b.width >= a.width - 1f })
                assertEquals(0f, grows.last().left, 0f)
                assertEquals("the page below is gone", 0, onAllNodesWithTag("tile").fetchSemanticsNodes().size)
                runOnUiThread { tab = "home" }
                assertTrue("back by the bar nothing grows", record(20) { box("tile") }.filterNotNull().let { stands -> stands.size > 15 && stands.all { abs(it.width - tile.width) < 1f } })
            }
        }) {
            TabPages(listOf("home", "insights"), tab) {
                Box(Modifier.fillMaxSize().testTag(it)) {
                    if (it == "home") Button({ tab = "insights" }, Modifier.testTag("tile").hlZoomSource(HLZoomTransitionRule.tile)) { Box(Modifier.size(180.dp, 120.dp)) }
                }
            }
        }
    }

    @Test
    fun `a tile comes up as it scrolls in, and stands once it is clear of the bar`() {
        val scroll = ScrollState(0)
        capture("motion-tile", before = {
            val tile = coordinates("tile")
            val window = tile.findRootCoordinates().size.height
            val sizes = (0..400 step 20).map { by ->
                runOnUiThread { scroll.dispatchRawDelta(by * pixelsPerDp - scroll.value) }
                waitForIdle()
                (window - tile.positionInRoot().y) / pixelsPerDp to tile.scale()
            }
            assertTrue("$sizes", sizes.filter { it.first <= 0 }.all { it.second < 0.965f })
            assertTrue("$sizes", sizes.filter { it.first > UnmeasuredMotion.scrollEntranceDistance.value + 2 }.let { clear -> clear.isNotEmpty() && clear.all { it.second == 1f } })
            assertTrue("it grows with the finger: $sizes", sizes.zipWithNext().all { (a, b) -> b.second >= a.second })
        }) {
            val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Box(Modifier.size(100.dp, height + 60.dp))
                Box(Modifier.hlScrollEntrance().testTag("tile").size(200.dp, 100.dp))
                Box(Modifier.size(100.dp, height))
            }
        }
    }

    // MARK: Numbers

    @Test
    fun `a count goes down without the line fading`() {
        var pending by mutableStateOf(3)
        capture("motion-count", before = {
            frameByFrame {
                runOnUiThread { pending = 2 }
                val lines = record(20) { onAllNodesWithTag("sync.status.syncingCount", useUnmergedTree = true).fetchSemanticsNodes().size }
                assertTrue("one line all the way: $lines", lines.all { it == 1 })
            }
        }) { SyncStatusCaption(SyncStatusCaption.CaptionState.Syncing(pending)) }
    }
}
