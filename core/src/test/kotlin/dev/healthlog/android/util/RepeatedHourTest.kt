package dev.healthlog.android.util

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/** The hour that comes twice in autumn: the first of the two is meant. */
class RepeatedHourTest {
    private fun halfPastTwo(zone: String, evening: String): Instant {
        val calendar = Calendar(ZoneId.of(zone))
        return calendar.dateBySettingTime(hour = 2, minute = 30, of = calendar.dateByAddingDays(1, to = Instant.parse(evening)))
    }

    @Test
    fun `half past two in Berlin is the one in summer time`() =
        assertEquals(Instant.parse("2026-10-25T00:30:00Z"), halfPastTwo("Europe/Berlin", evening = "2026-10-24T18:00:00Z"))

    @Test
    fun `half past two in Sydney is the one in summer time`() =
        assertEquals(Instant.parse("2026-04-04T15:30:00Z"), halfPastTwo("Australia/Sydney", evening = "2026-04-04T09:00:00Z"))
}
