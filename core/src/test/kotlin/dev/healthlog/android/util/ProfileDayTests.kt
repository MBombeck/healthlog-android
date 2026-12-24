package dev.healthlog.android.util

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The days of the server are those of the account's zone, wherever the phone is. */
class ProfileDayTests {
    /** Still the day before in Los Angeles. */
    private val now = Instant.parse("2026-06-19T03:00:00Z")
    private val losAngeles = ZoneId.of("America/Los_Angeles")
    private val tokyo = ZoneId.of("Asia/Tokyo")

    @Test
    fun `a moment lies on the day of the given zone`() {
        assertEquals("2026-06-18", ProfileDay.key(now, losAngeles))
        assertEquals("2026-06-19", ProfileDay.key(now, tokyo))
        assertEquals("2026-06-18", ProfileDay.key(ofAnchor = ProfileDay.anchor(now, losAngeles)))
    }

    @Test
    fun `a day comes back out of its anchor, and one the calendar has not is none`() {
        assertEquals("2026-03-29", ProfileDay.key(ofAnchor = checkNotNull(ProfileDay.anchor(forKey = "2026-03-29"))))
        for (key in listOf("2026-02-30", "not-a-day", "2026-13-01", "")) assertNull(key, ProfileDay.anchor(forKey = key))
    }

    @Test
    fun `days are counted on the calendar, also over a change of the clocks`() {
        assertEquals("2026-03-29", ProfileDay.key("2026-03-28", addingDays = 1))
        assertEquals("2026-03-30", ProfileDay.key("2026-03-29", addingDays = 1))
        assertEquals("2025-12-31", ProfileDay.key("2026-01-01", addingDays = -1))
        assertEquals("2025-06-18", ProfileDay.key("2026-06-18", addingDays = -365))
    }

    @Test
    fun `a day begins at midnight of the zone`() {
        assertEquals(Instant.parse("2026-06-18T07:00:00Z"), ProfileDay.startOfDay(forKey = "2026-06-18", timeZone = losAngeles))
        assertNull(ProfileDay.startOfDay(forKey = "2026-02-30", timeZone = losAngeles))
    }
}
