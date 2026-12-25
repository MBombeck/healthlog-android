package dev.healthlog.android.screens.insights

import dev.healthlog.android.screens.insights.sub.InsightsCycleTile
import org.junit.Assert.assertEquals
import org.junit.Test

class InsightsCycleTileTests {
    private fun learns(calendar: Int?, prediction: Int?, confirmed: Int, flag: Boolean? = false) =
        InsightsCycleTile.isStillLearning(calendarCyclesObserved = calendar, predictionCyclesObserved = prediction, confirmedCycleCount = confirmed, stillLearning = flag)

    @Test
    fun `it takes three cycles before the tile names a day`() {
        assertEquals(listOf(true, true, true, false, false, false), listOf(0, 1, 2, 3, 4, 12).map { learns(it, null, it) })
        assertEquals("the word of the server wins", true, learns(5, null, 5, flag = true))
    }

    @Test
    fun `the calendar counts first, then the prediction, then what was entered`() {
        assertEquals(false, learns(4, 1, 1))
        assertEquals(true, learns(null, 2, 9))
        assertEquals(false, learns(null, null, 3))
    }
}
