package dev.healthlog.android.screens.insights

import androidx.compose.ui.geometry.Rect
import dev.healthlog.android.models.MetricKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightsStripGeometryTests {
    private val peek = InsightsStripGeometry.peek

    private fun offset(min: Float, max: Float, offset: Float = 300f, viewport: Float = 400f, content: Float = 1200f) =
        InsightsStripGeometry.offsetToShow(min, max, offset, viewport, content, peek)

    @Test
    fun `a pill in view leaves the strip where it is`() {
        assertNull(offset(420f, 520f))
        assertNull(offset(300 + peek, 400f))
        assertNull(offset(500f, 700 - peek))
    }

    @Test
    fun `a pill past an edge brings the strip just far enough, with a peek of its neighbour`() {
        assertEquals(820 + peek - 400, offset(720f, 820f))
        assertEquals(150 - peek, offset(150f, 250f))
        assertEquals(710 + peek - 400, offset(640f, 710f))
    }

    @Test
    fun `the strip never scrolls past its ends, and not at all when everything fits`() {
        assertEquals(0f, offset(16f, 110f))
        assertEquals(800f, offset(1100f, 1184f))
        assertNull(offset(300f, 380f, offset = 0f, content = 390f))
        assertNull(offset(300f, 380f, offset = 0f, viewport = 0f, content = 0f))
    }

    @Test
    fun `a pill wider than the strip stands with its middle in the middle`() {
        assertEquals(400f, offset(400f, 800f, offset = 0f))
    }

    @Test
    fun `every page maps to its pill, and the pages of a group share one`() {
        val order = listOf(InsightsTabSelection.Overview) + listOf(MetricKind.weight, MetricKind.spo2, MetricKind.bodyTemperature, MetricKind.sleep).map(InsightsTabSelection::Metric)
        val entries = InsightsStripEntry.strip(from = order)
        val map = InsightsStripGeometry.entryIndexByPage(order, entries)
        assertEquals(listOf(0, 1, 2, 2, 3), map)
        assertEquals(entries.size, map.toSet().size)
    }

    @Test
    fun `at rest the capsule is the frame of the pill, half way it is half way`() {
        val frames = listOf(Rect(16f, 8f, 116f, 44f), Rect(124f, 8f, 264f, 44f), Rect(272f, 8f, 352f, 44f))
        val map = listOf(0, 1, 1, 2)
        fun at(progress: Float) = InsightsStripGeometry.indicatorFrame(progress, map, frames)
        assertEquals(frames[0], at(0f))
        assertEquals(frames[2], at(3f))
        assertEquals(Rect(70f, 8f, 190f, 44f), at(0.5f))
        // Inside a group the capsule rests.
        assertEquals(frames[1], at(1.4f))
        // Past the ends it stays on the last pill.
        assertEquals(frames[0], at(-0.3f))
        assertEquals(frames[2], at(3.4f))
        assertNull(InsightsStripGeometry.indicatorFrame(1f, map, emptyList()))
        assertNull(InsightsStripGeometry.indicatorFrame(1f, emptyList(), frames))
    }

    @Test
    fun `the capsule follows the place of the pager`() {
        var place = 2f
        val model = InsightsStripIndicatorModel { place }
        assertEquals(2f, model.progress)
        place = 2.5f
        assertEquals(2.5f, model.progress)
        assertTrue("a swipe to the next page is no jump", InsightsStripGeometry.jumpDistance > 1)
    }
}
