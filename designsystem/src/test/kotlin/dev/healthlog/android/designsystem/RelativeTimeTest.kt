package dev.healthlog.android.designsystem

import java.time.Duration
import java.time.Instant
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The largest whole unit of a distance, behind and ahead: the next dose lies ahead. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RelativeTimeTest {
    private val now = Instant.parse("2026-11-30T09:41:00Z")
    private fun words(distance: Duration, locale: Locale = Locale.US) = HLDateFormat.relativeTime(now + distance, now, locale)

    @Test
    fun `within a day the hours or minutes, in both directions`() {
        assertEquals("in 21 hours", words(Duration.ofMinutes(21 * 60 + 19)))
        assertEquals("21 hours ago", words(Duration.ofMinutes(-(21 * 60 + 19))))
        assertEquals("in 5 minutes", words(Duration.ofMinutes(5)))
        assertEquals("in 21 Stunden", words(Duration.ofHours(21), Locale.GERMANY))
    }

    @Test
    fun `beyond a day the day by its distance`() {
        assertEquals("in 3 days", words(Duration.ofDays(3)))
        assertEquals("3 days ago", words(Duration.ofDays(-3)))
    }
}
