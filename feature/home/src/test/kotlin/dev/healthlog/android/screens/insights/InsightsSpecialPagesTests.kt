package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.InsightsLayout
import dev.healthlog.android.models.InsightsLayoutTileId
import dev.healthlog.android.models.MetricKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InsightsSpecialPagesTests {
    private val overview = InsightsTabSelection.Overview

    private fun metric(kind: MetricKind) = InsightsTabSelection.Metric(kind)

    private fun special(page: InsightsSpecialPage) = InsightsTabSelection.Special(page)

    private fun page(selection: InsightsTabSelection) = InsightsStripEntry.Page(selection)

    private fun order(layout: InsightsLayout, kinds: Set<MetricKind> = emptySet(), specials: Set<InsightsSpecialPage> = emptySet()) = InsightsTabSelection.ordered(layout, kinds, specials)

    @Test
    fun `every special page is found by its slug, also by the German one, and a metric is none`() {
        for (page in InsightsSpecialPage.entries) assertEquals(page, InsightsSpecialPage.page(forSlug = page.slug))
        assertEquals(InsightsSpecialPage.mood, InsightsSpecialPage.page(forSlug = "stimmung"))
        assertEquals(InsightsSpecialPage.medications, InsightsSpecialPage.page(forSlug = "medikamente"))
        assertNull(InsightsSpecialPage.page(forSlug = InsightsLayoutTileId.weight))
        assertNull(InsightsSpecialPage.page(forSlug = InsightsLayoutTileId.overview))
    }

    @Test
    fun `only the special pages with something to show have a page and a pill`() {
        val layout = layout(InsightsLayoutTileId.mood, InsightsLayoutTileId.medications, InsightsLayoutTileId.workouts)
        assertEquals(listOf(overview), order(layout))
        val some = order(layout, specials = setOf(InsightsSpecialPage.medications, InsightsSpecialPage.workouts))
        assertEquals(listOf(overview, special(InsightsSpecialPage.medications), special(InsightsSpecialPage.workouts)), some)
        assertEquals(some.map(::page), InsightsStripEntry.strip(from = some))
    }

    @Test
    fun `special pages stand where the layout puts them, between the metrics`() {
        val order = order(
            layout(InsightsLayoutTileId.weight, InsightsLayoutTileId.mood, InsightsLayoutTileId.pulse, InsightsLayoutTileId.medications),
            setOf(MetricKind.weight, MetricKind.pulse), setOf(InsightsSpecialPage.mood, InsightsSpecialPage.medications),
        )
        assertEquals(listOf(overview, metric(MetricKind.weight), special(InsightsSpecialPage.mood), metric(MetricKind.pulse), special(InsightsSpecialPage.medications)), order)
    }

    @Test
    fun `what the wearable reports is one group right after the overview`() {
        val order = InsightsTabSelection.ordered(layout(InsightsLayoutTileId.weight), setOf(MetricKind.weight), recoveryKinds = listOf(MetricKind.recoveryScore, MetricKind.dayStrain))
        assertEquals(listOf(overview, metric(MetricKind.recoveryScore), metric(MetricKind.dayStrain), metric(MetricKind.weight)), order)
        assertEquals(
            listOf(page(overview), InsightsStripEntry.Group(InsightsMetricCategory.recovery, listOf(metric(MetricKind.recoveryScore), metric(MetricKind.dayStrain))), page(metric(MetricKind.weight))),
            InsightsStripEntry.strip(from = order),
        )
        // An old row of the layout with that name brings no page of its own.
        assertEquals(listOf(overview, metric(MetricKind.weight)), order(layout(InsightsLayoutTileId.weight, InsightsLayoutTileId.recovery), setOf(MetricKind.weight)))
    }

    @Test
    fun `the workouts fold into the activity, and alone they are a plain pill`() {
        val order = order(layout(InsightsLayoutTileId.walkingSpeed, InsightsLayoutTileId.workouts), setOf(MetricKind.walkingSpeed), setOf(InsightsSpecialPage.workouts))
        assertEquals(
            listOf(page(overview), InsightsStripEntry.Group(InsightsMetricCategory.activity, listOf(metric(MetricKind.walkingSpeed), special(InsightsSpecialPage.workouts)))),
            InsightsStripEntry.strip(from = order),
        )
    }

    @Test
    fun `the members of a group stand together where the first one stood`() {
        val order = order(layout(InsightsLayoutTileId.hrv, InsightsLayoutTileId.weight, InsightsLayoutTileId.pulse), setOf(MetricKind.hrv, MetricKind.weight, MetricKind.pulse))
        assertEquals(listOf(overview, metric(MetricKind.hrv), metric(MetricKind.pulse), metric(MetricKind.weight)), order)
    }

    @Test
    fun `the strip neither drops nor doubles a page`() {
        val order = order(
            layout(InsightsLayoutTileId.weight, InsightsLayoutTileId.workouts, InsightsLayoutTileId.hrv, InsightsLayoutTileId.oxygen, InsightsLayoutTileId.mood, InsightsLayoutTileId.medications),
            setOf(MetricKind.weight, MetricKind.hrv, MetricKind.spo2), InsightsSpecialPage.entries.toSet(),
        )
        val strip = InsightsStripEntry.strip(from = order).flatMap { if (it is InsightsStripEntry.Group) it.members else listOf((it as InsightsStripEntry.Page).selection) }
        assertEquals(order, strip)
    }

    @Test
    fun `the recordings of the heart stand with the heart, though the layout has no place for them`() {
        val order = order(layout(InsightsLayoutTileId.pulse, InsightsLayoutTileId.weight), setOf(MetricKind.pulse, MetricKind.weight), setOf(InsightsSpecialPage.ecg))
        assertEquals(listOf(overview, metric(MetricKind.pulse), special(InsightsSpecialPage.ecg), metric(MetricKind.weight)), order)
    }
}
