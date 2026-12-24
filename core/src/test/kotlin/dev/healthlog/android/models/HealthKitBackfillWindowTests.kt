package dev.healthlog.android.models

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/** How far back the first import reads. Cases of `HealthKitBackfillWindowTests`. */
class HealthKitBackfillWindowTests {
    private val now = Instant.parse("2024-05-14T08:00:00Z")
    private val utc = ZoneId.of("UTC")

    @Test
    fun `each window counts back in days of the calendar`() {
        assertEquals(Instant.parse("2024-05-07T08:00:00Z"), HealthKitBackfillWindow.sevenDays.lowerBound(now, utc))
        assertEquals(Instant.parse("2024-04-14T08:00:00Z"), HealthKitBackfillWindow.thirtyDays.lowerBound(now, utc))
        assertEquals(Instant.parse("2024-02-14T08:00:00Z"), HealthKitBackfillWindow.ninetyDays.lowerBound(now, utc))
        assertEquals(Instant.parse("2023-05-14T08:00:00Z"), HealthKitBackfillWindow.oneYear.lowerBound(now, utc))
        assertEquals(HealthKitBackfillWindow.distantPast, HealthKitBackfillWindow.allTime.lowerBound(now, utc))
        // Seven days over the change of the clocks keep the time of day.
        assertEquals(Instant.parse("2026-03-24T07:00:00Z"), HealthKitBackfillWindow.sevenDays.lowerBound(Instant.parse("2026-03-31T06:00:00Z"), ZoneId.of("Europe/Berlin")))
    }

    @Test
    fun `everything is the default, and the choice offers every window once`() {
        assertEquals(HealthKitBackfillWindow.allTime, HealthKitBackfillWindow.default)
        assertEquals(HealthKitBackfillWindow.entries.toList(), HealthKitBackfillWindow.pickerOrder)
    }
}
