package dev.healthlog.android.porting

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The Compose examples of PORTING.md, drawn in all four variants. */
class ComposeExamplesTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    @Test
    fun `rows keep their identity when one is removed`() {
        val state = AddMedicationSheetState().apply { onAppear() }
        val screen = capture("example-form", before = {
            onNodeWithTag("time.add").performClick()
            onNodeWithTag("time.add").performClick()
            onNodeWithTag("time.remove.1").performClick()
        }) { AddMedicationSheet(state) }
        assertEquals(listOf(8, 12), state.times.map { it.hour })
        assertEquals(1, screen.elements.count { it.id == "sheet.dirty" })
    }

    @Test
    fun `trailing content moves below the title at large sizes`() {
        val screen = capture("example-card") {
            HLCard("Blood pressure", trailing = { BasicText("More", Modifier.testTag("trailing")) }) {
                HLValueText(128.4, "mmHg", Modifier.testTag("value"))
            }
        }
        val title = screen.elements.single { it.label == "Blood pressure" }
        val trailing = screen.elements.single { it.id == "trailing" }
        assertEquals(variant == CaptureVariant.germanLargestFont, trailing.frame.y >= title.frame.y + title.frame.height)
        val separator = if (variant.language == "de") "," else "."
        assertEquals("128${separator}4 mmHg", screen.elements.single { it.id == "value" }.label)
    }

    @Test
    fun `combined elements read as one`() {
        var copied: String? = null
        val screen = capture("example-identifiers") {
            androidx.compose.foundation.layout.Column {
                ErrorBanner("Server error", "a1b2", copy = { copied = it })
                FactRow("Dose", "5 mg")
            }
        }
        val banner = screen.elements.single { it.id == "hl.errorBanner" }
        assertEquals("Error", banner.label)
        assertEquals("Server error", banner.value)
        assertEquals(listOf("Copy ID"), banner.actions)
        assertEquals("Dose, 5 mg", screen.elements.single { it.id == "fact.row" }.label)
        assertEquals(2, screen.elements.size)
        assertNull(copied)
    }

    @Test
    fun `the lens moves to the chosen segment`() {
        var selection by mutableStateOf("7")
        val screen = capture("example-segments", before = {
            onNodeWithTag("segment.30").performClick()
        }) {
            HLGlassPeriodSegments(listOf("7", "30", "90"), selection) { selection = it }
        }
        assertEquals("30", selection)
        val chosen = screen.elements.single { it.selected }
        assertEquals("30", chosen.label)
        assertEquals("button", chosen.role)
        assertEquals(chosen.frame.x, screen.elements.single { it.id == "lens" }.frame.x, 0.2)
    }

    @Test
    fun `a sheet opens at its first size and closes by hand`() {
        var item by mutableStateOf<String?>("a")
        val screen = capture("example-sheet") {
            Box(Modifier.fillMaxSize()) {
                HLSheet(item, HLSheetSize.standard, onDismiss = { item = null }) { BasicText("Sheet $it") }
            }
        }
        assertEquals(CaptureVariant.HEIGHT / 2.0, screen.elements.single { it.id == "hl.sheet" }.frame.y, 1.0)
    }

    @Test
    fun `dragging a sheet down hands the item back`() {
        var item by mutableStateOf<String?>("a")
        capture("example-sheet-closed", before = {
            onNodeWithTag("hl.sheet").performTouchInput { swipeDown() }
        }) { HLSheet(item, HLSheetSize.compact, onDismiss = { item = null }) { BasicText("Sheet $it") } }
        assertNull(item)
    }

    @Test
    fun `a page keeps its store and state while another lies on top`() {
        val router = AppRouter()
        val seen = mutableListOf<String?>()
        fun androidx.compose.ui.test.junit4.ComposeContentTestRule.detail() = onNodeWithTag("detail").fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.Text].single().text
        capture("example-navigation", before = {
            onNodeWithTag("list").performClick()
            waitForIdle()
            onNodeWithTag("detail").performClick()
            waitForIdle()
            seen += detail()
            onNodeWithTag("next").performClick()
            waitForIdle()
            seen += detail()
            runOnUiThread { router.medsPath.removeAt(router.medsPath.lastIndex) }
            waitForIdle()
            seen += detail()
        }) { MedicationsStack(router) }
        assertEquals(seen[0], seen[2])
        assertNotEquals("the same medication pushed twice is two pages", seen[0], seen[1])
    }
}
