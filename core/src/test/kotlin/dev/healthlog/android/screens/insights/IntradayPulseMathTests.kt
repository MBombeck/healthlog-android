package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.IntradayPulseDTO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The steps from day to day stand in `IntradayVitalTests`. */
class IntradayPulseMathTests {
    private fun series(vararg minutes: Int, count: Int = 3) = minutes.map { IntradayPulseDTO.Bucket(startMinute = it, mean = 70.0, count = count) }

    private fun runs(vararg minutes: Int, width: Int = 10) = IntradayPulseMath.runs(series(*minutes), bucketMinutes = width).map { run -> run.map { it.startMinute } }

    @Test
    fun `a missing stretch breaks the line, it is never drawn over`() {
        assertEquals(listOf(listOf(0, 10, 20, 30)), runs(0, 10, 20, 30))
        assertEquals(listOf(listOf(0, 10), listOf(30, 40)), runs(0, 10, 30, 40))
        assertEquals("single readings", 3, runs(60, 480, 1200).size)
        assertEquals("in any order", listOf(listOf(0, 10), listOf(30)), runs(30, 0, 10))
        assertTrue(runs().isEmpty())
    }

    @Test
    fun `an hourly series is whole at steps of an hour`() {
        assertEquals(1, runs(0, 60, 120, width = 60).size)
        assertEquals(3, runs(0, 60, 120).size)
    }

    @Test
    fun `only a day with holes says how much of it was measured`() {
        assertNull(IntradayPulseMath.coverage(series(0, 10, 20), bucketMinutes = 10))
        assertNull(IntradayPulseMath.coverage(series(0), bucketMinutes = 10))
        assertEquals(IntradayPulseMath.Coverage(readingCount = 6, hours = 3), IntradayPulseMath.coverage(series(540, 720), bucketMinutes = 10))
        assertEquals("never less than an hour", IntradayPulseMath.Coverage(readingCount = 2, hours = 1), IntradayPulseMath.coverage(series(0, 30, count = 1), bucketMinutes = 10))
    }

    @Test
    fun `the axis speaks in times of the day and ends at midnight`() {
        assertEquals(listOf("00:00", "09:00", "12:05", "24:00"), listOf(0, 540, 725, 1440).map { IntradayPulseMath.minuteLabel(it) })
    }
}
