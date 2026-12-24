package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.RecompositionCounter
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * What is composed while something moves, written down for `port/probes.py`. A
 * motion begins and ends with a composition; the frames between only draw. What
 * runs in every other one of them stutters on a phone, and no picture shows it.
 */
class QuietMotionTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private val counter = RecompositionCounter()

    @Before
    fun once() = assumeTrue(variant == CaptureVariant.germanLight)

    /** Shows [content], lets [begin] start the motion and counts what runs while [move] goes through [FRAMES] frames. */
    private fun motion(
        name: String,
        begin: ComposeContentTestRule.() -> Unit,
        move: ComposeContentTestRule.() -> Unit = { record(FRAMES) {} },
        content: @Composable () -> Unit,
    ) {
        capture("motion-quiet-$name", before = {
            frameByFrame {
                begin()
                // What starts to move may be composed for it.
                record(3) {}
                quiet("motion-quiet-$name", FRAMES, counter.during(mainClock) { move() })
            }
        }, content = content)
    }

    @Test
    fun `the counter sees what runs in every frame`() {
        var frame by mutableStateOf(0)
        lateinit var runs: Map<String, Int>
        capture("motion-counter", before = {
            frameByFrame {
                runs = counter.during(mainClock) {
                    repeat(FRAMES) {
                        runOnUiThread { frame += 1 }
                        record(1) {}
                    }
                }
            }
        }) { Text("Bild $frame") }
        assertTrue("$runs", runs.any { (name, count) -> name.startsWith("designsystem.Text") && count >= FRAMES - 1 })
    }

    // MARK: Sheet

    private var isShown by mutableStateOf(false)

    @Composable
    private fun PageWithSheet(whenReady: (HLSheetStack) -> Unit = {}) {
        Text("Seite")
        Sheet(isShown, { isShown = false }) {
            HLSheetScaffold("Titel", Modifier.testTag("sheet")) {
                whenReady(LocalHlSheetStack.current!!)
                Column { repeat(8) { HLRowTitle("Zeile $it") } }
            }
        }
    }

    private fun ComposeContentTestRule.present() {
        runOnUiThread { isShown = true }
        waitForIdle()
    }

    @Test
    fun `a sheet rises`() = motion("sheet-rises", begin = { present() }) { PageWithSheet() }

    @Test
    fun `a sheet follows the finger`() = motion(
        "sheet-dragged",
        begin = {
            present()
            record(80) {}
            touch("sheet") { down(Offset(centerX, 20.dp.toPx())) }
            drag("sheet", frames = 4, step = 12f)
        },
        move = { drag("sheet", FRAMES, step = 6f) },
    ) { PageWithSheet() }

    @Test
    fun `a page slides into the sheet`() {
        lateinit var stack: HLSheetStack
        isShown = true
        motion(
            "sheet-page",
            begin = {
                record(80) {}
                runOnUiThread { stack.push("one") { Box(Modifier.fillMaxSize()) { Text("one") } } }
            },
        ) { PageWithSheet { stack = it } }
    }

    // MARK: Page

    @Test
    fun `the lens moves to another period`() {
        var range by mutableStateOf(HLTimeRange.entries.first())
        motion("lens", begin = { runOnUiThread { range = HLTimeRange.entries.last() } }) { HLFloatingPeriodControl(HLTimeRange.entries, range, { range = it }) }
    }

    @Test
    fun `a page is pulled to be refreshed`() = motion(
        "refresh",
        begin = {
            touch("page") { down(Offset(centerX, 200.dp.toPx())) }
            drag("page", frames = 4, step = 10f)
        },
        move = { drag("page", FRAMES, step = 4f) },
    ) {
        HlPullToRefresh({}) {
            HLPage(Modifier.testTag("page")) { Column(Modifier.fillMaxWidth()) { repeat(30) { Text("Zeile $it", Modifier.height(60.dp)) } } }
        }
    }

    @Test
    fun `the offline banner comes down`() {
        var isOnline by mutableStateOf(true)
        motion("banner", begin = { runOnUiThread { isOnline = false } }) { ReachabilityBanner(isOnline) }
    }

    @Test
    fun `the way back stands up from below`() {
        var action: String? by mutableStateOf(null)
        motion("undo", begin = { runOnUiThread { action = "Lisinopril" } }) { HLUndoToastSlot(action, { it }, { 600 }, onUndo = {}, onDismiss = {}) }
    }

    private companion object {
        const val FRAMES = 20
    }
}
