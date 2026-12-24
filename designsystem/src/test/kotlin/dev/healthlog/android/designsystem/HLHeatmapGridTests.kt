package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.util.Calendar
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HLHeatmapGridTests {
    private fun room(window: Int): Dp = minOf(HLLayout.readableWidth, window.dp - HLLayout.pageMargin * 2) - HLLayout.cardInset * 2 - 16.dp

    @Test
    fun `the grid never runs out of its card, and its dots never grow over ten`() {
        for (window in listOf(320, 440, 466, 540, 616, 637, 669, 712, 744, 834, 919, 1032, 1133, 1376)) for (weeks in listOf(1, 4, 5, 8, 12, 26, 53)) {
            val width = room(window)
            val column = HLHeatmapMetrics.column(width, weeks)
            val side = HLHeatmapMetrics.side(width, weeks)
            assertTrue("$weeks weeks at $window", column * weeks + HLHeatmapMetrics.gap(weeks) * (weeks - 1) <= width + 0.01.dp)
            assertTrue(side <= column && side <= HLHeatmapMetrics.maximumSide && side >= 3.dp)
        }
    }

    @Test
    fun `on the phone twelve weeks and half a year keep the full dot`() =
        listOf(4, 5, 8, 12, 26).forEach { assertEquals(10.dp, HLHeatmapMetrics.side(room(440), it)) }

    @Test
    fun `every row has its letter up to half a year, every other one in a year`() {
        assertEquals((0..6).toList(), (0..6).filter { HLHeatmapMetrics.showsLabel(it, 26) })
        assertEquals(listOf(0, 2, 4, 6), (0..6).filter { HLHeatmapMetrics.showsLabel(it, 53) })
    }

    @Test
    fun `today stands in the last column on its row, days ahead are empty`() {
        fun back(row: Int, column: Int, first: Int = 2) = HLHeatmapMetrics.daysBack(row, column, weeks = 12, today = 5, firstWeekday = first)
        assertEquals(listOf(0, 3, null, 6), listOf(back(3, 11), back(0, 11), back(4, 11), back(4, 10)))
        assertEquals("the week starts on Sunday", 0, back(4, 11, first = 1))
    }

    @Test
    fun `the date of a cell is a start of day in the calendar it is given`() {
        val calendar = Calendar(ZoneId.of("Asia/Tokyo"))
        // Friday the 19th in Tokyo.
        val now = Instant.parse("2026-06-18T20:00:00Z")
        fun date(row: Int) = HLHeatmapMetrics.date(row, column = 11, weeks = 12, now = now, calendar = calendar, firstWeekday = 2)
        assertEquals(calendar.startOfDay(now), date(4))
        assertEquals(Instant.parse("2026-06-14T15:00:00Z"), date(0))
        assertNull(date(5))
    }

    @Test
    fun `a day of 25 hours moves no date`() {
        val calendar = Calendar(ZoneId.of("Europe/Berlin"))
        val monday = Instant.parse("2026-10-26T10:00:00Z")
        assertEquals(Instant.parse("2026-10-24T22:00:00Z"), HLHeatmapMetrics.date(row = 6, column = 10, weeks = 12, now = monday, calendar = calendar, firstWeekday = 2))
    }

    @Test
    fun `enough history counts whole days`() {
        val now = Instant.ofEpochSecond(1_715_990_400)
        val calendar = Calendar(ZoneId.of("Europe/Berlin"))
        fun enough(days: Int) = HLHeatmapMetrics.hasEnoughHistory(calendar.dateByAddingDays(-days, to = now), minimumDays = 14, now = now, calendar = calendar)
        assertFalse(HLHeatmapMetrics.hasEnoughHistory(null, minimumDays = 1, now = now))
        assertEquals(listOf(false, true), listOf(13, 14).map(::enough))
    }
}
