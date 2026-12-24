package dev.healthlog.android.screens.glp1

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The schedule ends at the dose of today. Nothing beyond it is ever named. */
class TitrationCatalogTimelineTests {
    private val ladder = listOf(2.5, 5.0, 7.5, 10.0, 12.5, 15.0)

    /** The doses, checked for one mark that stands on the last of them. */
    private fun doses(current: Double?, ladder: List<Double> = this.ladder): List<Double> {
        val steps = TitrationCatalogTimeline.resolve(ladderMg = ladder, currentDoseMg = current)
        if (steps.isNotEmpty()) assertEquals(List(steps.size - 1) { false } + true, steps.map { it.isCurrent })
        return steps.map { it.doseMg }
    }

    @Test
    fun `it ends at the dose of today`() {
        assertEquals(listOf(2.5, 5.0, 7.5), doses(7.5))
        assertEquals(listOf(2.5), doses(2.5))
        assertEquals(listOf(2.5, 5.0, 7.5, 10.0), doses(10.0))
        assertEquals(ladder, doses(15.0))
        assertEquals(ladder, doses(20.0))
        assertEquals("a dose between two steps counts as the lower", listOf(2.5, 5.0), doses(6.0))
        assertEquals(listOf(2.5, 5.0), doses(5.0000000001))
    }

    @Test
    fun `there is none without a dose, below the first step, or with one step alone`() {
        assertTrue(doses(null).isEmpty())
        assertTrue(doses(1.0).isEmpty())
        assertTrue(doses(5.0, ladder = listOf(5.0)).isEmpty())
        assertTrue(doses(null, ladder = emptyList()).isEmpty())
    }

    @Test
    fun `what is no dose is left out, and the rest is put in order`() {
        assertEquals(listOf(2.5, 5.0), doses(5.0, ladder = listOf(2.5, Double.NaN, -1.0, 5.0, 0.0, 7.5)))
        assertEquals(listOf(2.5, 5.0), doses(5.0, ladder = listOf(7.5, 2.5, 5.0)))
    }
}
