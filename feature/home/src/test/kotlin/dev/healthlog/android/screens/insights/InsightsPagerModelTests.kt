package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.InsightsLayoutTileId
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.stores.AppRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** With the cases of `InsightsPagerTransitionTests` and `InsightsDeepLinkEmptySpecialTests`. */
class InsightsPagerModelTests {
    private val overview = InsightsTabSelection.Overview
    private val bmi = InsightsTabSelection.Metric(MetricKind.bmi)
    private val weight = InsightsTabSelection.Metric(MetricKind.weight)
    private val resting = InsightsTabSelection.Metric(MetricKind.restingHeartRate)
    private val energy = InsightsTabSelection.Metric(MetricKind.activeEnergy)
    private val pulse = InsightsTabSelection.Metric(MetricKind.pulse)
    private val mood = InsightsTabSelection.Special(InsightsSpecialPage.mood)
    private val ecg = InsightsTabSelection.Special(InsightsSpecialPage.ecg)
    private val order = listOf(overview, bmi, resting, energy, mood)

    @Test
    fun `a landing builds its page alone, and those beside it follow`() {
        val model = InsightsPagerModel()
        assertEquals(setOf(overview), model.realized)
        model.realizeWindow(resting, order, neighbours = false)
        assertEquals(setOf(overview, resting), model.realized)
        model.realizeWindow(resting, order)
        assertEquals(setOf(overview, bmi, resting, energy), model.realized)
        model.realizeWindow(overview, order)
        assertTrue("a page that was built stays", energy in model.realized)
    }

    @Test
    fun `what was there once stays for the session`() {
        val model = InsightsPagerModel()
        model.mergeSeenKinds(setOf(MetricKind.bmi, MetricKind.weight))
        model.mergeSeenKinds(setOf(MetricKind.pulse))
        assertEquals(setOf(MetricKind.bmi, MetricKind.weight, MetricKind.pulse), model.seenKinds)
        model.mergeSeenSpecials(setOf(InsightsSpecialPage.mood))
        model.mergeSeenSpecials(emptySet())
        assertEquals(setOf(InsightsSpecialPage.mood), model.seenSpecials)
    }

    @Test
    fun `a link shows its page at once, a tap slides to the next page and jumps to one further away`() {
        fun transition(source: InsightsPagerModel.PageSelectionSource, reduceMotion: Boolean = false, distance: Int = 1) = InsightsPagerModel.pageScrollTransition(source, reduceMotion, distance)
        val (link, tap) = InsightsPagerModel.PageSelectionSource.deepLink to InsightsPagerModel.PageSelectionSource.interactive
        assertEquals(InsightsPagerModel.PageTransition.instant, transition(link))
        assertEquals(InsightsPagerModel.PageTransition.animated, transition(tap))
        assertEquals(InsightsPagerModel.PageTransition.instant, transition(tap, reduceMotion = true))
        assertEquals(InsightsPagerModel.PageTransition.instant, transition(tap, distance = 2))
        assertEquals(1, InsightsPagerModel.pageDistance(from = overview, to = bmi, `in` = order))
        assertEquals(3, InsightsPagerModel.pageDistance(from = energy, to = overview, `in` = order))
        assertEquals(Int.MAX_VALUE, InsightsPagerModel.pageDistance(from = pulse, to = overview, `in` = order))
    }

    private fun reconciled(current: List<InsightsTabSelection>, live: List<InsightsTabSelection>, atOverview: Boolean = false, wanted: InsightsTabSelection = bmi) =
        InsightsPagerModel.reconciledPagerOrder(current, live, settledAtOverview = atOverview, requiredTargets = listOf(wanted))

    @Test
    fun `a new order waits as long as it would move a page under a finger`() {
        val current = listOf(overview, bmi)
        val live = listOf(overview, energy, pulse, bmi)
        assertEquals("the very first order", live, reconciled(emptyList(), live))
        assertEquals("a page in front of the shown one", current, reconciled(current, live))
        assertEquals("pages that only join at the end", current + weight, reconciled(current, current + weight))
        assertEquals("on the first page nothing moves", live, reconciled(current, live, atOverview = true))
        assertEquals("the page someone waits for", current + weight, reconciled(current, listOf(overview, energy, bmi, weight), wanted = weight))
        assertEquals("it joins its group", listOf(overview, resting, pulse, bmi), reconciled(listOf(overview, resting, bmi), listOf(overview, energy, resting, bmi, pulse), wanted = pulse))
    }

    @Test
    fun `on the first page the order that waited is taken over`() {
        val model = InsightsPagerModel()
        model.reconcilePagerOrder(listOf(overview, bmi), isAtRest = true)
        model.select(bmi)
        val live = listOf(overview, energy, bmi)
        model.reconcilePagerOrder(live, isAtRest = true)
        assertEquals(listOf(overview, bmi), model.pagerOrder)
        model.land(on = overview, live = live)
        assertEquals(live, model.pagerOrder)
    }

    @Test
    fun `a second tap on the pill counts, and a page that was left starts at its top`() {
        val model = InsightsPagerModel()
        model.select(bmi)
        assertEquals(0, model.activePageRetapCount)
        model.select(bmi)
        assertEquals(1, model.activePageRetapCount)
        model.noteLeft(bmi)
        assertEquals("it is still the one shown", 0, model.visit(of = bmi))
        model.select(overview)
        model.noteLeft(bmi)
        assertEquals(1, model.visit(of = bmi))
    }

    @Test
    fun `a page that is gone leads back to the first one, and so does the tab`() {
        val model = InsightsPagerModel()
        model.select(bmi)
        model.returnToOverviewIfGone(order)
        assertEquals(bmi, model.selection)
        model.returnToOverviewIfGone(listOf(overview))
        assertEquals(overview, model.selection)
        val router = AppRouter()
        model.select(bmi)
        model.returnToRootIfRequested(router)
        assertEquals("nobody asked", bmi, model.selection)
        router.requestInsightsRoot()
        model.returnToRootIfRequested(router)
        assertEquals(overview, model.selection)
        model.select(bmi)
        model.returnToRootIfRequested(router)
        assertEquals("a request counts once", bmi, model.selection)
    }

    private val live = listOf(overview, weight, pulse)

    private fun asked(slug: String, model: InsightsPagerModel = InsightsPagerModel(), live: List<InsightsTabSelection> = this.live): InsightsPagerModel {
        val router = AppRouter()
        router.openInsights(slug)
        model.stageInsightsMetricIfRequested(router, live)
        return model
    }

    @Test
    fun `a link to a page that is there opens it at once`() {
        val model = asked(InsightsLayoutTileId.pulse)
        assertEquals(pulse, model.selection)
        assertTrue(model.pendingDeepLinkJump)
        assertNull(model.pendingMetricTarget)
    }

    @Test
    fun `a link that comes before its page waits for it and leaves the order alone`() {
        val model = InsightsPagerModel()
        model.reconcilePagerOrder(live, isAtRest = true)
        model.select(weight)
        asked(InsightsLayoutTileId.mood, model)
        assertEquals(live, model.pagerOrder)
        assertEquals(weight, model.selection)
        assertEquals(mood, model.pendingMetricTarget)
        assertFalse("its source has not answered", model.admitStagedSpecialIfSettled())
        model.markSpecialSettled(InsightsSpecialPage.mood)
        assertTrue(model.admitStagedSpecialIfSettled())
        assertTrue(InsightsSpecialPage.mood in model.seenSpecials)
        model.tryApplyStagedMetric(live + mood)
        assertEquals(mood, model.selection)
        assertTrue(mood in model.pagerOrder)
        assertNull(model.pendingMetricTarget)
    }

    @Test
    fun `only a page that was asked for and whose source answered is let in without data`() {
        val model = InsightsPagerModel()
        model.markSpecialSettled(InsightsSpecialPage.mood)
        assertFalse("nobody asked", model.admitStagedSpecialIfSettled())
        asked(InsightsLayoutTileId.bmi, model)
        assertFalse("a metric is no such page", model.admitStagedSpecialIfSettled())
        asked(InsightsSpecialPage.ecg.slug, model)
        assertFalse("another source answered", model.admitStagedSpecialIfSettled())
        model.markSpecialSettled(InsightsSpecialPage.ecg)
        assertTrue(model.admitStagedSpecialIfSettled())
        model.tryApplyStagedMetric(live + ecg)
        assertEquals(ecg, model.selection)
    }

    @Test
    fun `an address this app has no page for opens the overview`() {
        for (slug in listOf("unknown", InsightsSpecialPage.workouts.slug)) {
            val model = InsightsPagerModel()
            model.select(weight)
            asked(slug, model)
            assertEquals(slug, overview, model.selection)
            assertNull(model.pendingMetricTarget)
        }
    }

    @Test
    fun `the address of the recovery opens the first page of the group, or the overview when there is none`() {
        val recovery = InsightsTabSelection.Metric(MetricKind.dayStrain)
        assertEquals(recovery, asked(InsightsLayoutTileId.recovery, live = listOf(overview, recovery, weight)).selection)
        val model = InsightsPagerModel()
        model.select(weight)
        asked(InsightsLayoutTileId.recovery, model)
        assertEquals("it waits for the answer", weight, model.selection)
        model.abandonStagedCategoryIfEmpty(InsightsMetricCategory.recovery, live)
        assertEquals(overview, model.selection)
        assertNull(model.pendingCategoryTarget)
    }
}
