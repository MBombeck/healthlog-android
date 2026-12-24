package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** The period bar picks the segment under the finger. */
class HLPeriodBarDragSelectTests(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private val ltr = List(5) { Rect(it * 60f, 0f, (it + 1) * 60f, 44f) }

    @Before
    fun germanOnly() = assumeTrue(variant == CaptureVariant.germanLight)

    @Test
    fun `every point of a segment's width selects it, label or not`() = assertEquals(
        listOf(0, 0, 1, 2, 4),
        listOf(0f, 59.9f, 60f, 150f, 299f).map { HLGlassPeriodSegments.segment(at = it, ltr) },
    )

    @Test
    fun `a finger past either end keeps the end segment`() =
        assertEquals(listOf(0, 4, 4), listOf(-40f, 300f, 900f).map { HLGlassPeriodSegments.segment(at = it, ltr) })

    @Test
    fun `a mirrored bar, the frames stand right to left and the touch follows them`() =
        assertEquals(listOf(4, 0, 4), listOf(10f, 290f, -5f).map { HLGlassPeriodSegments.segment(at = it, ltr.reversed()) })

    @Test
    fun `a gap between segments goes to the nearer one`() {
        val gapped = listOf(Rect(0f, 0f, 50f, 44f), Rect(60f, 0f, 110f, 44f))
        assertEquals(listOf(0, 1), listOf(52f, 58f).map { HLGlassPeriodSegments.segment(at = it, gapped) })
    }

    @Test
    fun `before the bar is laid out no segment is picked`() {
        assertNull(HLGlassPeriodSegments.segment(at = 10f, emptyList()))
        assertNull(HLGlassPeriodSegments.segment(at = 10f, listOf(ltr[0], null)))
    }

    @Test
    fun `the rim is a hairline, not a frame`() {
        assertEquals(0.5.dp, HLFloatingCapsuleEdge.lineWidth)
        assertTrue(HLFloatingCapsuleEdge.highlightOpacity <= 0.6 && HLFloatingCapsuleEdge.aquaOpacity <= 0.2)
    }

    /** iOS has no test for the touch itself; its gesture belongs to the system, the one here does not. */
    @Test
    fun `the period is chosen once, when the finger lifts`() {
        val periods = HLTimeRange.entries
        var chosen by mutableStateOf(periods.first())
        val heard = mutableListOf<HLTimeRange>()
        capture("period-bar-slide", before = {
            val bar = onNodeWithTag("hl.periodBar")
            bar.performTouchInput {
                down(Offset(width / periods.size / 2f, height / 2f))
                moveTo(Offset(width / 2f, height / 2f))
                moveTo(Offset(width - 1f, height - 1f))
            }
            waitForIdle()
            assertEquals("not while the finger rests", emptyList<HLTimeRange>(), heard)
            bar.performTouchInput { up() }
            waitForIdle()
            assertEquals(listOf(periods.last()), heard)

            // A touch the system takes away chooses nothing.
            bar.performTouchInput {
                down(Offset(1f, height / 2f))
                cancel()
            }
            waitForIdle()
            assertEquals(1, heard.size)

            // TalkBack has one button per period.
            val tab = SemanticsMatcher.keyIsDefined(SemanticsProperties.Role)
            val second = onNode(hasContentDescription(periods[1].rangeAccessibilityLabel) and tab)
            second.performSemanticsAction(SemanticsActions.OnClick)
            waitForIdle()
            second.assertIsSelected()
            assertEquals(listOf(periods.last(), periods[1]), heard)
        }) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                HLGlassPeriodSegments(periods, chosen, {
                    heard += it
                    chosen = it
                })
            }
        }
    }
}
