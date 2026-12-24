package dev.healthlog.android.screens.shared

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Screens/HistoryLineChartTests.swift. */
class HistoryLineChartTests {
    private fun point(id: String, seconds: Long, value: Double) = HistoryLineChart.Point(id, Instant.ofEpochSecond(seconds), value)

    @Test
    fun ordersOldestToNewest() {
        val ordered = HistoryLineChart.ordered(listOf(point("c", 300, 12.0), point("a", 100, 8.0), point("b", 200, 10.0)))
        assertEquals(listOf("a", "b", "c"), ordered.map { it.id })
    }

    /** The one with the words beside it. */
    @Test
    fun lastPointIsNewest() {
        val ordered = HistoryLineChart.ordered(listOf(point("old", 100, 4.0), point("new", 999, 20.0), point("mid", 500, 11.0)))
        assertEquals("new", ordered.last().id)
        assertTrue(ordered.dropLast(1).all { it.date < ordered.last().date })
    }

    @Test
    fun singlePoint() = assertEquals(listOf("only"), HistoryLineChart.ordered(listOf(point("only", 42, 7.0))).map { it.id })

    @Test
    fun emptySeries() = assertTrue(HistoryLineChart.ordered(emptyList()).isEmpty())
}
