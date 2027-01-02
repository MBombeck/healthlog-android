package dev.healthlog.android.designsystem

import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.CapturedScreen
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.robolectric.shadows.ShadowDialog

/** A sheet under the finger: where it stands, when it goes, and that its caller hears of it. */
class SheetTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private var dismissals = 0

    /** Somebody turns the text size up from the quick settings while a form is half filled. */
    @Test
    fun `a larger text does not empty the form in a sheet`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        var density by mutableStateOf(Density(3f, 1f))
        var opened = 0
        val screen = capture("sheet-test-density", before = {
            runOnIdle { density = Density(3f, 1.3f) }
            waitForIdle()
        }) {
            CompositionLocalProvider(LocalDensity provides density) {
                Sheet(true, {}) {
                    val number = remember { ++opened }
                    HLSheetScaffold("Titel") { Text("Formular $number") }
                }
            }
        }
        assertEquals(listOf("Formular 1"), screen.texts.map { it.text }.filter { "Formular" in it })
    }

    /**
     * Near its full height a sheet is wider, and in a wider one a text can need a
     * line less. The sheet of the sources moved up and down between the two for
     * as long as it was open.
     */
    @Test
    fun `a sheet as high as its text comes to rest`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val high = CaptureVariant.HEIGHT.dp - CaptureVariant.TOP_INSET.dp - HLSheet.barAllowance - 30.dp
        // The capture waits until nothing moves any more.
        val screen = capture("sheet-test-fitted") {
            Sheet(true, {}) {
                var measured by remember { mutableStateOf(0.dp) }
                HLSheetScaffold("Titel", Modifier.testTag("sheet"), size = HLSheetSize.content(measured)) {
                    BoxWithConstraints(Modifier.verticalScroll(rememberScrollState())) {
                        val height = if (maxWidth < (CaptureVariant.WIDTH - 12).dp) high else high - 40.dp
                        Box(Modifier.height(height).onSizeChanged { measured = height })
                    }
                }
            }
        }
        assertEquals("at the higher of the two", CaptureVariant.TOP_INSET + 30.0, screen.elements.first { it.id == "sheet" }.frame.y, 1.0)
    }

    /** The top of the sheet's title bar after [gesture], and how often the sheet was dismissed. */
    private fun run(size: HLSheetSize, isDirty: Boolean = false, gesture: ComposeContentTestRule.() -> Unit): Pair<Double?, Int> =
        sheet(size, isDirty, gesture = gesture).elements.firstOrNull { it.id == "sheet" }?.frame?.y to dismissals

    private fun sheet(size: HLSheetSize, isDirty: Boolean = false, name: String = "sheet-test", gesture: ComposeContentTestRule.() -> Unit): CapturedScreen {
        assumeTrue(variant == CaptureVariant.germanLight)
        return capture(name, before = gesture) {
            var isShown by remember { mutableStateOf(true) }
            Text("Seite")
            Sheet(isShown, {
                dismissals += 1
                isShown = false
            }) {
                HLSheetScaffold("Titel", Modifier.testTag("sheet"), size = size, action = HLSheetAction.save { true }, isDirty = isDirty) { Text("Inhalt") }
            }
        }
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
    fun `a form stands right under the status bar, a picker at half height`() {
        assertEquals(CaptureVariant.TOP_INSET.toDouble() to 0, run(HLSheetSize.Form) {})
    }

    /** Otherwise Android fills both bars with black over a light page. */
    @Test
    fun `the window of a sheet draws behind the bars of the system`() {
        var flags = 0
        run(HLSheetSize.Form) { runOnIdle { flags = checkNotNull(ShadowDialog.getLatestDialog().window).attributes.flags } }
        assertTrue(flags and WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS != 0)
    }

    @Test
    fun `half height is half of the window`() {
        assertEquals(CaptureVariant.HEIGHT / 2.0 to 0, run(HLSheetSize.Standard) {})
    }

    /** With the three buttons the last row of a sheet as high as its rows lay under them, and a tap on it went to the start page of the phone. */
    @Test
    fun `a sheet as high as its content stands above the three buttons`() {
        buttonStrip = 48
        assertEquals(CaptureVariant.HEIGHT - 300.0 - 48 to 0, run(HLSheetSize.Fitted(300.dp)) {})
    }

    @Test
    fun `a pull up raises a sheet with two heights`() {
        assertEquals(CaptureVariant.TOP_INSET.toDouble() to 0, run(HLSheetSize.Standard) { drag(-300f) })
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
        assertEquals(CaptureVariant.TOP_INSET.toDouble() to 0, run(HLSheetSize.Form, isDirty = true) { drag(700f) })
    }

    @Test
    fun `a cover takes the whole window and cannot be pulled away`() {
        val screen = sheet(HLSheetSize.Cover, name = "sheet-cover") {
            waitForIdle()
            assertEquals(CaptureVariant.HEIGHT * 3, onNodeWithTag("sheet").fetchSemanticsNode().size.height)
            assertEquals(CaptureVariant.WIDTH * 3, onNodeWithTag("sheet").fetchSemanticsNode().size.width)
            drag(700f)
        }
        val frames = screen.elements.associate { it.id to it.frame }
        assertEquals(0.0, frames.getValue("sheet").y, 0.0)
        assertEquals(0, dismissals)
        assertEquals("the cross stands under the status bar", true, frames.getValue(HLSheetBar.closeIdentifier).y >= CaptureVariant.TOP_INSET)
    }

    @Test
    fun `a cover closes by its cross`() {
        assertEquals(null to 1, run(HLSheetSize.Cover) { onNodeWithTag(HLSheetBar.closeIdentifier).performClick() })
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
