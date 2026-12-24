package dev.healthlog.android.designsystem

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HLChartHourAxisTests {
    private val day = Instant.parse("2026-12-01T00:00:00Z")

    private fun minutes(until: Int) = HLChartDateAxis.clockTicks(day..day.plusSeconds(until * 60L), ZoneOffset.UTC).map { ((it.epochSecond - day.epochSecond) / 60).toInt() }

    @Test
    fun `a full day has a tick every six hours and none at its edges`() = assertEquals(listOf(360, 720, 1080), minutes(1440))

    @Test
    fun `a day still running keeps one to four ticks, away from the edges`() {
        for (hour in 2..23) {
            val ticks = minutes(hour * 60)
            assertTrue("$hour: $ticks", ticks.size in 1..4)
            val edge = hour * 60 * HLChartDateAxis.edgeMargin
            assertTrue("$hour: $ticks", ticks.all { it >= edge && it <= hour * 60 - edge })
        }
    }

    @Test
    fun `a night reads in the zone it was slept in`() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        val start = Instant.parse("2026-12-01T14:00:00Z")
        assertEquals(listOf(0, 2, 4, 6), HLChartDateAxis.clockTicks(start..start.plusSeconds(8 * 3600), tokyo).map { it.atZone(tokyo).hour })
    }
}
