package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.ComplianceDay
import dev.healthlog.android.screens.medications.ComplianceStatusPalette.Status
import dev.healthlog.android.stores.ComplianceHeatmapWeeks
import dev.healthlog.android.util.ProfileDay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** With the cases of `ComplianceHeatmapProfileZoneTests`. */
class ComplianceHeatmapSectionTests {
    private val now = Instant.parse("2026-06-19T10:00:00Z")
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun day(key: String, scheduled: Int = 1, taken: Int = 1) = ComplianceDay(date = checkNotNull(ProfileDay.anchor(forKey = key)), scheduled = scheduled, taken = taken)

    /** The day so many before the 19th. */
    private fun back(days: Long, scheduled: Int = 1, taken: Int = 1) = day(LocalDate.parse("2026-06-19").minusDays(days).toString(), scheduled, taken)

    private fun isEnough(days: List<ComplianceDay>) = ComplianceHeatmapSection.hasEnoughHistory(`in` = days, now = now)

    @Test
    fun `the grid waits for a course of ninety days, counted from the oldest day with a dose`() {
        assertFalse(isEnough(emptyList()))
        assertFalse(isEnough(listOf(back(0), back(89))))
        assertFalse(isEnough(List(84) { back(it.toLong()) }))
        assertTrue(isEnough(List(120) { back(it.toLong()) }))
        assertTrue("one old day is enough", isEnough(listOf(back(90))))
        // The server fills the window with empty days: they are no history.
        assertFalse(isEnough(List(182) { back(it.toLong(), scheduled = if (it < 10) 1 else 0, taken = if (it < 10) 1 else 0) }))
        assertTrue(isEnough(List(182) { back(it.toLong(), scheduled = if (it <= 91) 1 else 0, taken = 0) }))
    }

    @Test
    fun `every choice of the settings has its title`() {
        assertEquals(listOf(4, 8, 12, 26), ComplianceHeatmapWeeks.entries.map { it.rawValue })
        assertEquals(4, ComplianceHeatmapWeeks.entries.map(ComplianceHeatmapSection::titleKey).toSet().size)
    }

    @Test
    fun `a day is taken, partly or missed, and nothing without a dose`() {
        fun status(scheduled: Int, taken: Int) = ComplianceStatusPalette.status(`for` = back(0, scheduled, taken))
        assertEquals(Status.none, ComplianceStatusPalette.status(`for` = null as ComplianceDay?))
        assertEquals(Status.none, status(0, 0))
        assertEquals(Status.taken, status(2, 2))
        assertEquals(Status.partial, status(2, 1))
        assertEquals(Status.missed, status(3, 0))
        assertEquals("one more than planned", Status.taken, status(1, 2))
        assertEquals(listOf(Status.taken, Status.partial, Status.missed), ComplianceStatusPalette.legendStatuses)
    }

    @Test
    fun `the mean speaks of the weeks that are drawn, and days without a dose do not pull it down`() {
        val days = List(182) { back(it.toLong(), scheduled = 2, taken = if (it < 28) 1 else 2) }
        val four = ComplianceHeatmapSection.days(days, inWeeks = 4, now = now, timeZone = berlin)
        assertEquals("2026-05-25", four.minOf { ProfileDay.key(ofAnchor = it.date) })
        assertEquals(26, four.size)
        assertEquals(0.5, checkNotNull(ComplianceHeatmapSection.meanRate(four)), 0.0)
        assertTrue(checkNotNull(ComplianceHeatmapSection.meanRate(ComplianceHeatmapSection.days(days, inWeeks = 26, now = now, timeZone = berlin))) > 0.9)
        assertEquals(1.0, checkNotNull(ComplianceHeatmapSection.meanRate(listOf(back(0), back(1, 0, 0)))), 0.0)
        assertNull(ComplianceHeatmapSection.meanRate(listOf(back(1, 0, 0))))
    }

    @Test
    fun `weeks of missed doses keep their grid, weeks without a dose say so`() {
        assertFalse(ComplianceHeatmapSection.hasNoDoses(listOf(back(0, 2, 0))))
        assertTrue(ComplianceHeatmapSection.hasNoDoses(listOf(back(0, 0, 0))))
        assertTrue(ComplianceHeatmapSection.hasNoDoses(emptyList()))
    }

    private fun row(key: String) = LocalDate.parse(key).dayOfWeek.value - 1

    @Test
    fun `the cells are the days of the profile, west and east of Greenwich`() {
        val days = listOf(day("2026-06-17", 2, 0), day("2026-06-18", 2, 1), day("2026-06-19", 2, 2))
        fun cell(key: String, at: String, zone: String) =
            ComplianceHeatmapSection.day(forRow = row(key), column = 11, weeks = 12, `in` = days, now = Instant.parse(at), timeZone = ZoneId.of(zone))
        val evening = "2026-06-19T03:00:00Z"
        assertEquals(1, cell("2026-06-18", evening, "America/Los_Angeles")?.taken)
        assertEquals(0, cell("2026-06-17", evening, "America/Los_Angeles")?.taken)
        assertNull("Friday has not begun there", cell("2026-06-19", evening, "America/Los_Angeles"))
        assertEquals(2, cell("2026-06-19", "2026-06-18T20:00:00Z", "Asia/Tokyo")?.taken)
    }

    @Test
    fun `every day that counts has a cell`() {
        val zone = ZoneId.of("America/Los_Angeles")
        val at = Instant.parse("2026-06-19T03:00:00Z")
        val days = List(182) { back(it.toLong()) }
        val shown = ComplianceHeatmapSection.days(days, inWeeks = 4, now = at, timeZone = zone).map { it.date }.toSet()
        val cells = (0..6).flatMap { row -> (0..3).mapNotNull { ComplianceHeatmapSection.day(row, it, 4, days, at, zone)?.date } }.toSet()
        assertEquals(shown, cells)
        assertNotNull(shown.firstOrNull())
    }
}
