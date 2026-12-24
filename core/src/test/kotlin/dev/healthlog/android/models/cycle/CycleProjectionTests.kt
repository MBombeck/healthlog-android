package dev.healthlog.android.models.cycle

import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Stores/CycleProjectionTests.swift. The words of the card are in `CycleCalendarV1391Tests`. */
class CycleProjectionTests {
    private fun decode(extra: String) = hlJson.decodeFromString<CycleCalendarResponse>("""{"days":[]$extra}""")

    private val threeCycles = ""","projection":[
        {"k":1,"start":"2026-12-01","periodLength":5,"bandStart":"2026-11-29","bandEnd":"2026-12-03"},
        {"k":2,"start":"2026-12-29","periodLength":5,"bandStart":"2026-12-25","bandEnd":"2027-01-02"},
        {"k":3,"start":"2027-01-26","periodLength":5,"bandStart":"2027-01-20","bandEnd":"2027-02-01"}],"projectionState":"OK""""

    @Test
    fun decodesProjection() {
        val calendar = decode(threeCycles)
        assertEquals(listOf(1, 2, 3), calendar.projection?.map { it.k })
        assertEquals("2027-01-02", calendar.projection?.get(1)?.bandEnd)
        assertEquals(CycleProjectionState.ok, calendar.projectionState)
    }

    @Test
    fun olderServer() {
        val calendar = decode("")
        assertNull(calendar.projection)
        assertNull(calendar.projectionState)
        assertEquals(CycleUpcomingContent.None, CycleUpcomingContent.resolve(null, null, showsNextPeriod = true))
    }

    /** It takes the card with it, not the calendar. */
    @Test
    fun malformedProjection() {
        val calendar = decode(""","projection":"nope","projectionState":"OK"""")
        assertNull(calendar.projection)
        assertTrue(calendar.days.isEmpty())
    }

    @Test
    fun unknownState() {
        assertEquals(CycleProjectionState.unknown, decode(""","projection":[],"projectionState":"SOMETHING_NEW"""").projectionState)
        assertEquals(CycleUpcomingContent.None, CycleUpcomingContent.resolve(emptyList(), CycleProjectionState.unknown, showsNextPeriod = true))
    }

    @Test
    fun encodesForCache() {
        val calendar = decode(threeCycles)
        val again = hlJson.decodeFromString<CycleCalendarResponse>(hlJson.encodeToString(calendar))
        assertEquals(calendar.projection, again.projection)
        assertEquals(CycleProjectionState.ok, again.projectionState)
    }

    /** The card above names the next period already. The list is what the server sent, never longer. */
    @Test
    fun skipsNextPeriodBesidePrediction() {
        val projection = checkNotNull(decode(threeCycles).projection)
        assertEquals(CycleUpcomingContent.Cycles(projection.drop(1)), CycleUpcomingContent.resolve(projection, CycleProjectionState.ok, showsNextPeriod = true))
        assertEquals(CycleUpcomingContent.Cycles(projection), CycleUpcomingContent.resolve(projection, CycleProjectionState.ok, showsNextPeriod = false))
    }

    @Test
    fun learningLateAndOff() {
        val next = listOf(CycleProjectedCycle(k = 1, start = "2026-12-01", bandStart = "2026-11-29", bandEnd = "2026-12-03"))
        assertEquals(CycleUpcomingContent.None, CycleUpcomingContent.resolve(next, CycleProjectionState.learning, showsNextPeriod = true))
        assertEquals(CycleUpcomingContent.Late, CycleUpcomingContent.resolve(emptyList(), CycleProjectionState.late, showsNextPeriod = true))
        assertEquals(CycleUpcomingContent.None, CycleUpcomingContent.resolve(emptyList(), CycleProjectionState.off, showsNextPeriod = true))
    }
}
