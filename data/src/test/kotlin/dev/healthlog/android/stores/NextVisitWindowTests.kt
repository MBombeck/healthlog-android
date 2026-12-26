package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.ReportWindow
import dev.healthlog.android.repositories.EncountersRepository
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The days of a report for the next visit. What the sharing page makes of them: `SharingVisitWindowTests`. */
class NextVisitWindowTests : StoreTest() {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val now = Instant.parse("2026-11-05T10:00:00Z")

    private fun window(from: String, to: String = from) = checkNotNull(ReportWindow.of(from, to))

    @Test
    fun `only real days, and never a window that ends before it starts`() {
        assertNotNull(ReportWindow.of("2026-08-12", "2026-08-12"))
        assertNotNull(ReportWindow.of("2028-02-29", "2028-03-01"))
        for ((from, to) in listOf("2026-08-13" to "2026-08-12", "2026-02-30" to "2026-03-01", "2026-8-12" to "2026-11-18", "" to "2026-11-18")) {
            assertNull("$from to $to", ReportWindow.of(from, to))
        }
    }

    @Test
    fun `a day is as long as the clock makes it`() {
        val autumn = checkNotNull(window("2026-10-25").interval(berlin, now))
        assertEquals(Instant.parse("2026-10-24T22:00:00Z") to Instant.parse("2026-10-25T23:00:00Z"), autumn.start to autumn.end)
        val spring = checkNotNull(window("2026-03-29").interval(berlin, now))
        assertEquals(Duration.ofHours(23), Duration.between(spring.start, spring.end))
        for ((day, before) in listOf("2026-03-29" to "2026-03-28", "2026-10-25" to "2026-10-24")) {
            val there = checkNotNull(window(day).interval(tokyo, now))
            assertEquals(Instant.parse("${before}T15:00:00Z"), there.start)
            assertEquals(Duration.ofHours(24), Duration.between(there.start, there.end))
        }
    }

    @Test
    fun `a window into the future stops at now, and one that has not begun has nothing to show`() {
        val visit = window("2026-08-12", "2026-11-18")
        assertEquals(ReportWindow.Interval(Instant.parse("2026-08-11T22:00:00Z"), now), visit.interval(berlin, now))
        assertNull(window("2026-11-06", "2026-11-18").interval(berlin, now))
        val range = checkNotNull(visit.exportRange(berlin, now))
        assertEquals("2026-08-11T22:00:00Z" to "2026-11-05T10:00:00Z", range.startDate to range.endDate)
        assertNull(range.days)
    }

    @Test
    fun `it begins at midnight where the person lives`() {
        val window = window("2026-11-05", "2026-11-18")
        assertNull(window.interval(berlin, Instant.parse("2026-11-04T22:59:59Z")))
        val after = Instant.parse("2026-11-04T23:00:01Z")
        val first = checkNotNull(window.interval(berlin, after))
        assertEquals(1, Duration.between(first.start, first.end).seconds)
        assertEquals(Instant.parse("2026-11-04T15:00:00Z"), window.interval(tokyo, after)?.start)
    }

    @Test
    fun `the visits that are booked are asked for, and what stood out without naming any days`() = onMain {
        server.answer = {
            Answer.data(
                if (it.url.encodedPath == "/api/encounters") {
                    """{"upcoming":[],"past":[]}"""
                } else {
                    """{"from":"2026-08-12","to":"2026-11-05","anchor":"nextVisit","observations":[],"changes":[]}"""
                },
            )
        }
        val repository = EncountersRepository(world.api)
        assertEquals(emptyList<Any>(), repository.upcoming().upcoming)
        assertEquals("nextVisit", repository.notableSinceLastVisit().anchor)
        assertEquals(listOf("/api/encounters", "/api/day/notable"), server.requests.map { it.url.encodedPath })
        assertEquals("PLANNED", server.requests.first().url.queryParameter("status"))
        assertNull(server.requests.last().url.query)
    }
}
