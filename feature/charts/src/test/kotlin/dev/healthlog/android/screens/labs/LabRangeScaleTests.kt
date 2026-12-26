package dev.healthlog.android.screens.labs

import dev.healthlog.android.screens.ScreensTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where a reading stands on its range, and when the page of a marker draws the bar and when the chart. */
class LabRangeScaleTests : ScreensTest() {
    private fun figures(vararg values: Double?) = values.mapIndexed { index, value -> labRow("v$index", value) }

    private fun place(value: Double?, low: Double?, high: Double?, vararg previous: Double) = LabRangeScale.placement(value, previous.toList(), low, high)

    @Test
    fun `a range with two ends takes the middle half`() {
        assertEquals(LabRangeScale.Placement(0.25, 0.75, 0.5, emptyList(), 1.0, 3.0), place(2.0, 1.0, 3.0))
        val outside = place(3.4, 1.0, 3.0)!!
        assertTrue(outside.value > outside.bandEnd && outside.value < 1)
    }

    @Test
    fun `a value far outside widens the scale and keeps room at the edge`() {
        val above = place(30.0, 1.0, 3.0)!!
        assertTrue(above.value > 0.9 && above.value < 1 && above.bandEnd < 0.2)
        val below = place(-20.0, 1.0, 3.0)!!
        assertTrue(below.value > 0 && below.value < 0.1)
        assertTrue("an earlier one widens it too", place(2.0, 1.0, 3.0, 12.0)!!.let { it.previous.single() < 1 && it.bandEnd < 0.3 })
    }

    @Test
    fun `an open end runs to the edge`() {
        val most = place(2.1, null, 5.0)!!
        assertTrue(most.bandStart == 0.0 && most.bandEnd > most.value && most.bandEnd < 1 && most.low == null)
        val least = place(70.0, 40.0, null)!!
        assertTrue(least.bandStart > 0 && least.bandEnd == 1.0 && least.value > least.bandStart)
    }

    @Test
    fun `at most five earlier readings, and nothing leaves the bar`() {
        val placed = place(2.0, 1.0, 3.0, 0.5, 1.0, 1.5, 2.0, 2.5, 2.9)!!
        assertEquals(LabRangeScale.previousLimit, placed.previous.size)
        assertEquals(placed.previous.sorted(), placed.previous)
        for (value in listOf(-5.0, 0.0, 0.9, 1.0, 2.0, 3.0, 3.1, 100.0)) {
            for ((low, high) in listOf(1.0 to 3.0, null to 3.0, 1.0 to null)) {
                val on = place(value, low, high, value / 2, value * 2)!!
                assertTrue("$value on $low to $high", (on.previous + on.bandStart + on.bandEnd + on.value).all { it in 0.0..1.0 })
            }
        }
    }

    @Test
    fun `without a bound or a number there is no bar, and a range of one point has one`() {
        for (nothing in listOf(place(2.0, null, null), place(null, 1.0, 3.0), place(Double.NaN, 1.0, 3.0), place(2.0, Double.POSITIVE_INFINITY, null))) assertNull(nothing)
        val point = place(1.0, 1.0, 1.0)!!
        assertTrue(point.bandStart == point.bandEnd && point.value == point.bandStart && point.value in 0.0..1.0)
    }

    @Test
    fun `the range of the marker wins over the printed one`() {
        val latest = labRow("a", 2.5, low = 0.85, high = 1.15)
        assertEquals(LabRangeScale.Bounds(2.0, 3.0), LabRangeScale.bounds(labMarker("m", "INR", low = 2.0, high = 3.0), latest))
        assertEquals(LabRangeScale.Bounds(0.85, 1.15), LabRangeScale.bounds(null, latest))
    }

    @Test
    fun `the page hands on the readings before the newest, oldest first`() {
        assertEquals(listOf(2.0, 1.0), BiomarkerDetailScreen.earlierValues(figures(3.0, null, 1.0, 2.0)))
        assertTrue(BiomarkerDetailScreen.earlierValues(figures(3.0)).isEmpty())
    }

    @Test
    fun `a course needs two numbers, and one the bar can place needs no card of its own`() {
        assertFalse(BiomarkerDetailScreen.hasCourse(figures(1.0)))
        assertFalse(BiomarkerDetailScreen.hasCourse(figures(1.0, null)))
        assertTrue(BiomarkerDetailScreen.hasCourse(figures(1.0, 2.0)))
        assertFalse(BiomarkerDetailScreen.showsCourseCard(figures(1.0), 0.85, 1.15))
        assertTrue(BiomarkerDetailScreen.showsCourseCard(listOf(labRow("w", null, text = "positiv")), 0.85, 1.15))
        assertTrue(BiomarkerDetailScreen.showsCourseCard(figures(1.0), null, null))
        assertTrue(BiomarkerDetailScreen.showsCourseCard(figures(1.0, 1.1), 0.85, 1.15))
    }
}
