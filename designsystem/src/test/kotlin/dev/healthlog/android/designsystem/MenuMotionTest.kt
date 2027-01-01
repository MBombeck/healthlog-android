package dev.healthlog.android.designsystem

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** A menu goes as it came, and follows the back gesture. */
class MenuMotionTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private var chosen = 0

    @Before
    fun once() = assumeTrue(variant == CaptureVariant.germanLight)

    private fun ComposeContentTestRule.window(): View = (onNodeWithTag("entry").fetchSemanticsNode().root as ViewRootForTest).view

    /** How much there is to see in the window of the menu. */
    private fun View.ink(): Int {
        if (!isAttachedToWindow || width == 0) return 0
        val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }
        return (0 until width step 12).sumOf { x -> (0 until height step 12).sumOf { y -> Color.alpha(picture.getPixel(x, y)) } }
    }

    private fun assertGoes(seen: List<Int>) {
        assertTrue("it goes over several frames: $seen", seen.filter { it > 0 }.distinct().size >= 5)
        assertEquals("then it is gone", 0, seen.last())
    }

    private fun MenuContent.entries() = Button("Bearbeiten", systemImage = "pencil", identifier = "entry") { chosen++ }

    @Test
    fun `an entry acts at once, and the menu shrinks back`() {
        capture("motion-menu", before = {
            onNodeWithTag("button").performClick()
            waitForIdle()
            frameByFrame {
                val menu = window()
                onNodeWithTag("entry").performClick()
                assertEquals(1, chosen)
                val seen = record(20) { menu.ink() }
                assertTrue("nothing in it can be reached any more", onAllNodesWithTag("entry").fetchSemanticsNodes().isEmpty())
                assertGoes(seen)
            }
        }) { Box(Modifier.padding(40.dp)) { Menu({ entries() }, Modifier.testTag("button")) { Text("Mehr") } } }
    }

    @Test
    fun `the lifted menu follows the back gesture, comes back from it, or goes`() {
        capture("motion-menu-lifted", before = {
            onNodeWithTag("card").performTouchInput { longClick() }
            waitForIdle()
            frameByFrame {
                val menu = window()
                val back: OnBackPressedDispatcher = checkNotNull(menu.findViewTreeOnBackPressedDispatcherOwner()).onBackPressedDispatcher
                fun swipe(progress: Float) = BackEventCompat(0f, 0f, progress, BackEventCompat.EDGE_LEFT)
                val open = menu.ink()
                fun pull() {
                    runOnUiThread { back.dispatchOnBackStarted(swipe(0f)) }
                    record(2) {}
                    runOnUiThread { back.dispatchOnBackProgressed(swipe(0.8f)) }
                    val pulled = record(3) { menu.ink() }.last()
                    assertTrue("it follows: $pulled of $open", pulled in 1 until open)
                }
                pull()
                runOnUiThread { back.dispatchOnBackCancelled() }
                assertEquals("let go of, it is open again", open, record(20) { menu.ink() }.last())
                pull()
                runOnUiThread { back.onBackPressed() }
                assertGoes(record(20) { menu.ink() })
                assertFalse(menu.isAttachedToWindow)
                assertEquals(0, chosen)
            }
        }) { Box(Modifier.padding(40.dp)) { ContextMenu({ entries() }, Modifier.testTag("card")) { HLCard("Gewicht") { Text("80 kg") } } } }
    }
}
