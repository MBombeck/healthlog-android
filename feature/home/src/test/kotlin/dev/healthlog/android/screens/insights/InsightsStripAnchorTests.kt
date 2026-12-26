package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.MetricKind
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which pill the strip scrolls to for a page. */
class InsightsStripAnchorTests {
    private fun page(kind: MetricKind) = InsightsTabSelection.Metric(kind)
    private val workouts = InsightsTabSelection.Special(InsightsSpecialPage.workouts)

    private fun anchor(selection: InsightsTabSelection, vararg others: InsightsTabSelection) =
        InsightsStripEntry.strip(from = listOf(InsightsTabSelection.Overview) + others + selection).single { it.hosts(selection) }

    @Test
    fun `the only page of its group is its own pill, also one without a metric`() {
        assertEquals(InsightsStripEntry.Page(page(MetricKind.spo2)), anchor(page(MetricKind.spo2), page(MetricKind.weight)))
        assertEquals(InsightsStripEntry.Page(workouts), anchor(workouts, page(MetricKind.weight)))
    }

    @Test
    fun `one of two is the pill of the group`() {
        val members = listOf(page(MetricKind.spo2), page(MetricKind.bodyTemperature))
        assertEquals(InsightsStripEntry.Group(InsightsMetricCategory.vitals, members), anchor(members[1], members[0]))
    }

    @Test
    fun `every page has exactly one pill`() {
        val pages = listOf(InsightsTabSelection.Overview, workouts) + InsightsSpecialPage.entries.filter { it != InsightsSpecialPage.workouts }.map(InsightsTabSelection::Special) +
            listOf(MetricKind.weight, MetricKind.bloodPressure, MetricKind.spo2, MetricKind.bodyTemperature, MetricKind.steps, MetricKind.sleep).map(::page)
        val strip = InsightsStripEntry.strip(from = pages)
        assertEquals(pages.map { 1 }, pages.map { page -> strip.count { it.hosts(page) } })
    }
}
