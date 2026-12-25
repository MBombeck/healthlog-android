package dev.healthlog.android.screens.measure

import dev.healthlog.android.screens.ScreensTest
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The line under the time of an entry, while the phone and the account do not show the same clock. */
class EntryTimeZoneTest : ScreensTest() {
    private val now = Instant.parse("2026-11-30T17:05:00Z")
    private val newYork = ZoneId.of("America/New_York")

    private fun caption(account: String, phone: String, chosen: Instant = now) = EntryTimeZone.caption(chosen, now, ZoneId.of(account), ZoneId.of(phone))

    @Test
    fun `place and time of the account stand there only while the clocks differ`() {
        assertEquals("New York, 12:05", EntryTimeZone.caption(now, now, newYork, berlin))
        assertNull(EntryTimeZone.caption(now, now, berlin, berlin))
        assertNull("two zones with one clock are one", caption("Europe/Berlin", "Europe/Paris"))
    }

    @Test
    fun `a moment at which the clocks differed counts as well`() {
        // In winter Phoenix and Denver agree, in summer they do not.
        assertNull(caption("America/Phoenix", "America/Denver"))
        assertEquals("Phoenix, 10:05", caption("America/Phoenix", "America/Denver", chosen = Instant.parse("2026-07-01T12:00:00Z")))
    }

    @Test
    fun `a zone without a place is named by its distance`() {
        assertEquals("UTC, 17:05", caption("Etc/UTC", "Europe/Berlin"))
        assertEquals("UTC-04:00, 13:05", caption("Etc/GMT+4", "Europe/Berlin"))
    }
}
