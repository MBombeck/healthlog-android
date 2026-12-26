package dev.healthlog.android.screens.workouts

import dev.healthlog.android.models.ActivityCalendarSummary
import dev.healthlog.android.models.WorkoutsSummaryLayout
import dev.healthlog.android.models.WorkoutsSummaryLayout.Measure
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.insights.sub.InsightsWorkoutsPage
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `WorkoutsPagingPresentationTests.swift`, and the words of the summary from `Workouts150Tests.swift`. */
class WorkoutsPagingPresentationTests : RuleTest(Locale.GERMANY) {
    @Test
    fun `a list that is not complete says how much of it is there`() {
        assertEquals("50 von 730 Trainings", WorkoutsListSummary.headerText(loaded = 50, total = 730))
        assertEquals("50 von 730 Trainings geladen", WorkoutsListSummary.headerAccessibilityLabel(loaded = 50, total = 730))
    }

    @Test
    fun `a complete list has its number, which is the one of the server`() {
        val complete = WorkoutsListSummary.headerText(loaded = 730, total = 730)
        assertTrue(complete, "730" in complete && "von" !in complete)
        assertEquals(complete, WorkoutsListSummary.headerAccessibilityLabel(loaded = 730, total = 730))
        assertTrue("60" in WorkoutsListSummary.headerText(loaded = 61, total = 60))
        assertTrue("0" in WorkoutsListSummary.headerText(loaded = 0, total = null))
    }

    @Test
    fun `the foot is empty before the first page, then loads, fails or ends`() {
        fun state(loaded: Boolean, more: Boolean, failed: Boolean) = WorkoutsPagingFooterState.resolve(hasLoadedPage = loaded, hasMorePages = more, hasPageError = failed)
        assertEquals(WorkoutsPagingFooterState.hidden, state(loaded = false, more = false, failed = false))
        assertEquals(WorkoutsPagingFooterState.hidden, state(loaded = false, more = true, failed = true))
        assertEquals(WorkoutsPagingFooterState.loading, state(loaded = true, more = true, failed = false))
        assertEquals(WorkoutsPagingFooterState.failed, state(loaded = true, more = true, failed = true))
        assertEquals(WorkoutsPagingFooterState.end, state(loaded = true, more = false, failed = false))
    }

    @Test
    fun `the next page is asked for one screen before the end`() {
        assertFalse(InsightsWorkoutsPage.isNearEnd(lastVisible = 7, visible = 8, total = 50))
        assertFalse(InsightsWorkoutsPage.isNearEnd(lastVisible = 40, visible = 8, total = 50))
        assertTrue(InsightsWorkoutsPage.isNearEnd(lastVisible = 41, visible = 8, total = 50))
        assertTrue(InsightsWorkoutsPage.isNearEnd(lastVisible = 49, visible = 8, total = 50))
        assertFalse(InsightsWorkoutsPage.isNearEnd(lastVisible = null, visible = 0, total = 0))
    }

    @Test
    fun `the change reads as the server sent it, and none is no line`() {
        assertNull(WorkoutsSummaryText.change(null))
        assertNull(WorkoutsSummaryText.change(Double.NaN))
        val above = checkNotNull(WorkoutsSummaryText.change(0.18))
        val below = checkNotNull(WorkoutsSummaryText.change(-0.07))
        assertTrue("$above / $below", "18" in above && "7" in below && "-" !in below)
        assertEquals(WorkoutsSummaryText.change(0.001), WorkoutsSummaryText.change(-0.001))
    }

    @Test
    fun `only a measure the account has data for can be chosen`() {
        val measures = WorkoutsSettingsMenu.measures(ActivityCalendarSummary.Available(steps = false, activeMinutes = true, load = true))
        assertEquals(listOf(Measure.activeMinutes, Measure.load), measures)
        assertEquals(Measure.activeMinutes, WorkoutsSettingsMenu.shownMeasure(WorkoutsSummaryLayout.default, measures))
    }
}
