package dev.healthlog.android.models

import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `NextVisitWindowTests.swift` and `TreatmentSeriesContractTests.swift`: the days before a visit, and whether a server has series. */
class NextVisitDaysTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val now = Instant.parse("2026-11-05T10:00:00Z")

    private fun window(from: String, to: String) = checkNotNull(ReportWindow.of(from = from, to = to))

    private fun seconds(interval: ReportWindow.Interval?): Double = checkNotNull(interval).let { it.end.timeIntervalSince(it.start) }

    @Test
    fun `only days the calendar has, and the first before the last`() {
        assertNotNull(ReportWindow.of(from = "2026-08-12", to = "2026-08-12"))
        assertNull(ReportWindow.of(from = "2026-08-13", to = "2026-08-12"))
        assertNull(ReportWindow.of(from = "2026-02-30", to = "2026-03-01"))
        assertNull(ReportWindow.of(from = "2026-8-12", to = "2026-11-18"))
        assertNull(ReportWindow.of(from = "", to = "2026-11-18"))
        assertNotNull(ReportWindow.of(from = "2028-02-29", to = "2028-03-01"))
    }

    @Test
    fun `a day the clocks change in is as long as it is`() {
        assertEquals(25 * 3600.0, seconds(window("2026-10-25", "2026-10-25").interval(berlin, now)), 0.0)
        assertEquals(23 * 3600.0, seconds(window("2026-03-29", "2026-03-29").interval(berlin, now)), 0.0)
        for (day in listOf("2026-03-29", "2026-10-25")) assertEquals(24 * 3600.0, seconds(window(day, day).interval(tokyo, now)), 0.0)
    }

    @Test
    fun `it ends now and never begins later`() {
        val interval = checkNotNull(window("2026-08-12", "2026-11-18").interval(berlin, now))
        assertEquals(Instant.parse("2026-08-11T22:00:00Z"), interval.start)
        assertEquals(now, interval.end)
        assertNull(window("2026-11-06", "2026-11-18").interval(berlin, now))
        val first = window("2026-11-05", "2026-11-18")
        assertNull(first.interval(berlin, Instant.parse("2026-11-04T22:59:59Z")))
        assertEquals(1.0, seconds(first.interval(berlin, Instant.parse("2026-11-04T23:00:01Z"))), 0.0)
        assertEquals(Instant.parse("2026-11-04T15:00:00Z"), first.interval(tokyo, Instant.parse("2026-11-04T23:00:01Z"))?.start)
    }

    @Test
    fun `the list of series says whether there are any, for one version of the server`() {
        val defaults = InMemoryUserDefaults(emptyMap())
        assertFalse(TreatmentSeriesCapability.isAvailable(defaults))
        TreatmentSeriesCapability.noteServerVersion("1.50.0", defaults)
        TreatmentSeriesCapability.record(TreatmentSeriesCapability.Probe.available, defaults)
        TreatmentSeriesCapability.record(TreatmentSeriesCapability.Probe.of(HLError.Offline), defaults)
        TreatmentSeriesCapability.noteServerVersion("1.50.0", defaults)
        assertTrue(TreatmentSeriesCapability.isAvailable(defaults))
        TreatmentSeriesCapability.noteServerVersion("1.49.0", defaults)
        assertFalse(TreatmentSeriesCapability.isAvailable(defaults))
        TreatmentSeriesCapability.record(TreatmentSeriesCapability.Probe.available, defaults)
        TreatmentSeriesCapability.record(TreatmentSeriesCapability.Probe.of(HLError.Server(404, null, "x")), defaults)
        assertFalse(TreatmentSeriesCapability.isAvailable(defaults))
    }
}
