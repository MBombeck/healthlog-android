package dev.healthlog.android.screens.insights

import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLTimeRange
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.util.Calendar
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

/** Transferred from HealthLogTests/Screens/Mood/InsightsMoodPagePeriodTests.swift. */
class InsightsMoodPagePeriodTests {
    private val noon = Instant.parse("2023-11-14T12:00:00Z")

    private fun span(vararg daysAgo: Long) = InsightsMoodPage.spanDays(
        of = daysAgo.map { MoodEntry(id = "mood-$it", recordedAt = noon.minus(Duration.ofDays(it)), score = 3) }, calendar = Calendar(ZoneOffset.UTC),
    )

    @Test
    fun spans() {
        assertEquals(0, span())
        assertEquals(0, span(5))
        assertEquals(200, span(200, 10, 0))
    }

    @Test
    fun thePeriodFollowsHowFarTheEntriesReach() {
        val periods = mapOf(
            0 to HLTimeRange.month, 7 to HLTimeRange.month, 30 to HLTimeRange.month, 31 to HLTimeRange.sixMonths, 90 to HLTimeRange.sixMonths,
            91 to HLTimeRange.year, 200 to HLTimeRange.year, span(365, 1) to HLTimeRange.year, span(14, 0) to HLTimeRange.month,
        )
        assertEquals(periods, periods.mapValues { InsightsMoodPage.defaultPeriod(forSpanDays = it.key) })
    }

    /** "No entries yet" is an answer of the server, not what stands there while it is asked. */
    @Test
    fun nothingIsEmptyBeforeTheServerAnswered() {
        fun phase(hasEntries: Boolean = false, didLoad: Boolean = false, hasFailed: Boolean = false) = InsightsMoodPage.phase(hasEntries, didLoad, hasFailed) {}
        assertEquals(HLLoadPhase.Loading, phase())
        assertEquals(HLLoadPhase.Error {}, phase(hasFailed = true))
        assertEquals(HLLoadPhase.Empty, phase(didLoad = true))
        assertEquals(HLLoadPhase.Loaded, phase(hasEntries = true, hasFailed = true))
    }
}
