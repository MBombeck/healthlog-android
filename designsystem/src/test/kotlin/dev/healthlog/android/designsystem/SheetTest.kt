package dev.healthlog.android.designsystem

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** A sheet under the finger: where it stands, when it goes, and that its caller hears of it. */
class SheetTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    /** The top of the sheet's title bar after [gesture], and how often the sheet was dismissed. */
    private fun run(size: HLSheetSize, isDirty: Boolean = false, gesture: ComposeContentTestRule.() -> Unit): Pair<Double?, Int> {
        assumeTrue(variant == CaptureVariant.germanLight)
        var dismissals = 0
        val screen = capture("sheet-test", before = gesture) {
            var isShown by remember { mutableStateOf(true) }
            Text("Seite")
            Sheet(isShown, {
                dismissals += 1
                isShown = false
            }) {
                HLSheetScaffold("Titel", Modifier.testTag("sheet"), size = size, action = HLSheetAction.save { true }, isDirty = isDirty) { Text("Inhalt") }
            }
        }
        return screen.elements.firstOrNull { it.id == "sheet" }?.frame?.y to dismissals
    }

    private fun ComposeContentTestRule.drag(distance: Float) = onNodeWithTag("sheet").performTouchInput {
        val start = Offset(centerX, 20.dp.toPx())
        down(start)
        // Slowly, so the place decides and not the speed.
        repeat(20) {
            advanceEventTime(40)
            moveBy(Offset(0f, distance.dp.toPx() / 20))
        }
        advanceEventTime(400)
        up()
    }

    @Test
    fun `a form stands eight points under the status bar, a picker at half height`() {
        assertEquals(CaptureVariant.TOP_INSET + 8.0 to 0, run(HLSheetSize.Form) {})
    }

    @Test
    fun `half height is half of the window`() {
        assertEquals(CaptureVariant.HEIGHT / 2.0 to 0, run(HLSheetSize.Standard) {})
    }

    @Test
    fun `a pull up raises a sheet with two heights`() {
        assertEquals(CaptureVariant.TOP_INSET + 8.0 to 0, run(HLSheetSize.Standard) { drag(-300f) })
    }

    @Test
    fun `a pull down closes it and tells the caller once`() {
        assertEquals(null to 1, run(HLSheetSize.Form) { drag(700f) })
    }

    @Test
    fun `the cross and the check close it once`() {
        assertEquals(null to 1, run(HLSheetSize.Form) { onNodeWithTag(HLSheetBar.closeIdentifier).performClick() })
    }

    @Test
    fun `a confirmed form closes`() {
        assertEquals(null to 1, run(HLSheetSize.Form) { onNodeWithTag(HLSheetBar.confirmIdentifier).performClick() })
    }

    @Test
    fun `unsaved input holds the sheet against a pull`() {
        assertEquals(CaptureVariant.TOP_INSET + 8.0 to 0, run(HLSheetSize.Form, isDirty = true) { drag(700f) })
    }

    @Test
    fun `the resistance past an edge starts at half and never reaches the length of the view`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        assertEquals(0f, rubberBand(0f, 800f))
        assertEquals(5.46f, rubberBand(10f, 800f), 0.01f)
        assertEquals(-5.46f, rubberBand(-10f, 800f), 0.01f)
        assertEquals(true, rubberBand(100_000f, 800f) < 800f)
    }
}
