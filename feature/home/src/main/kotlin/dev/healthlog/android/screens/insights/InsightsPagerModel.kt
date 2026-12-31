package dev.healthlog.android.screens.insights

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.InsightsLayoutTileId
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.stores.AppRouter
import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Which page of the insights is shown, in which order the pages stand, and what
 * a link that came early is waiting for. The pager follows it; a swipe that has
 * come to rest is told to it with [land].
 */
@Stable
class InsightsPagerModel {
    var selection: InsightsTabSelection by mutableStateOf(InsightsTabSelection.Overview)
        private set

    /** The order pager and strip draw. It changes only where no page moves under a finger, see [reconciledPagerOrder]. */
    var pagerOrder: List<InsightsTabSelection> by mutableStateOf(emptyList())
        private set

    /** The next change of [selection] comes from a link and is shown at once. */
    var pendingDeepLinkJump = false

    /** A page asked for that is not there yet. */
    var pendingMetricTarget: InsightsTabSelection? = null
        private set

    /** A whole group asked for; its first page is shown as soon as there is one. */
    var pendingCategoryTarget: InsightsMetricCategory? = null
        private set

    /** What was there once in this session. The latest readings only reach some weeks back, and a page does not leave while someone stands on it. */
    var seenKinds: Set<MetricKind> by mutableStateOf(emptySet())
        private set
    var seenSpecials: Set<InsightsSpecialPage> by mutableStateOf(emptySet())
        private set
    var seenRecoveryKinds: Set<MetricKind> by mutableStateOf(emptySet())
        private set

    /** The pages whose source has answered in this session. */
    var settledSpecials: Set<InsightsSpecialPage> = emptySet()
        private set

    /** Counts the taps on the pill of the page that is shown. */
    var activePageRetapCount by mutableIntStateOf(0)
        private set

    /** The pages that were built once. They stay, so a swipe back shows them at once. */
    var realized: Set<InsightsTabSelection> by mutableStateOf(setOf(InsightsTabSelection.Overview))
        private set

    /** The first page was asked for by the shell; what was heard already. */
    private var handledRootRequests = 0
    private val visits = mutableMapOf<InsightsTabSelection, Int>()
    private val states = mutableMapOf<MetricKind, InsightsMetricScreenState>()

    /** The state of a metric page, made the first time it is shown and kept with its chart. */
    fun screenState(`for`: MetricKind, make: () -> InsightsMetricScreenState): InsightsMetricScreenState = states.getOrPut(`for`, make)

    fun select(page: InsightsTabSelection) {
        if (page == selection) activePageRetapCount += 1 else selection = page
    }

    /** A swipe has come to rest on a page. */
    fun land(on: InsightsTabSelection, live: List<InsightsTabSelection>) {
        selection = on
        if (on == InsightsTabSelection.Overview) reconcilePagerOrder(live, isAtRest = true)
    }

    /** Builds a page, and with [neighbours] those beside it. */
    fun realizeWindow(around: InsightsTabSelection, order: List<InsightsTabSelection>, neighbours: Boolean = true) {
        val index = order.indexOf(around)
        if (index < 0) return
        val reach = if (neighbours) 1 else 0
        realized = realized + order.subList(maxOf(0, index - reach), minOf(order.size, index + reach + 1))
    }

    fun visit(of: InsightsTabSelection): Int = visits[of] ?: 0

    /** The page went out of the pager: next time it starts at its top. */
    fun noteLeft(page: InsightsTabSelection) {
        if (page != selection) visits[page] = visit(page) + 1
    }

    /** @param isAtRest the pager stands still on [selection] */
    fun reconcilePagerOrder(live: List<InsightsTabSelection>, isAtRest: Boolean, forceFull: Boolean = false) {
        pagerOrder = reconciledPagerOrder(
            pagerOrder, live,
            settledAtOverview = forceFull || isAtRest && selection == InsightsTabSelection.Overview,
            requiredTargets = listOfNotNull(selection, pendingMetricTarget),
        )
    }

    fun mergeSeenKinds(live: Set<MetricKind>) {
        seenKinds = seenKinds + live
    }

    fun mergeSeenRecoveryKinds(live: List<MetricKind>) {
        seenRecoveryKinds = seenRecoveryKinds + live
    }

    fun mergeSeenSpecials(live: Set<InsightsSpecialPage>) {
        seenSpecials = seenSpecials + live
    }

    fun markSpecialSettled(page: InsightsSpecialPage) {
        settledSpecials = settledSpecials + page
    }

    /** A link to a page without data: its source has answered, so the page opens and says itself that there is nothing. */
    fun admitStagedSpecialIfSettled(): Boolean {
        val page = (pendingMetricTarget as? InsightsTabSelection.Special)?.page ?: return false
        if (page !in settledSpecials || page in seenSpecials) return false
        seenSpecials = seenSpecials + page
        return true
    }

    /** The order the strip shows no longer holds the page: back to the first one. */
    fun returnToOverviewIfGone(order: List<InsightsTabSelection>) {
        if (selection !in order) selection = InsightsTabSelection.Overview
    }

    /** The shell asked for the first page. */
    fun returnToRootIfRequested(router: AppRouter) {
        if (router.insightsRootRequestCount == handledRootRequests) return
        handledRootRequests = router.insightsRootRequestCount
        selection = InsightsTabSelection.Overview
    }

    /** Takes the page the router keeps for the insights, once. */
    fun stageInsightsMetricIfRequested(router: AppRouter, live: List<InsightsTabSelection>) {
        val slug = router.consumePendingInsightsMetric() ?: return
        val kind = InsightsTabSlug.metricKind(forSlug = slug)
        val page = InsightsSpecialPage.page(forSlug = slug)
        pendingCategoryTarget = null
        pendingMetricTarget = when {
            kind != null -> InsightsTabSelection.Metric(kind)
            page != null -> InsightsTabSelection.Special(page)
            else -> null
        }
        // The page joins the strip at once and says itself when there is nothing, whatever is still being read.
        if (kind != null) seenKinds = seenKinds + kind
        if (pendingMetricTarget == null) {
            // What the wearable reports was one page once; its address opens the first of the group.
            if (InsightsLayoutTileId.normalize(slug) != InsightsLayoutTileId.recovery) return jumpToOverview()
            pendingCategoryTarget = InsightsMetricCategory.recovery
        }
        tryApplyStagedMetric(live)
    }

    /** The source of the group has answered and there is no page in it. */
    fun abandonStagedCategoryIfEmpty(category: InsightsMetricCategory, live: List<InsightsTabSelection>) {
        if (pendingCategoryTarget != category || live.any { InsightsCategoryGroups.category(it) == category }) return
        pendingCategoryTarget = null
        jumpToOverview()
    }

    /** Shows the page a link asked for as soon as it is there. */
    fun tryApplyStagedMetric(live: List<InsightsTabSelection>) {
        pendingCategoryTarget?.let { category ->
            pendingMetricTarget = live.firstOrNull { InsightsCategoryGroups.category(it) == category } ?: return
            pendingCategoryTarget = null
        }
        val target = pendingMetricTarget ?: return
        if (target !in live) return
        if (target !in pagerOrder) reconcilePagerOrder(live, isAtRest = false, forceFull = true)
        pendingMetricTarget = null
        if (selection == target) return
        pendingDeepLinkJump = true
        selection = target
    }

    private fun jumpToOverview() {
        if (selection == InsightsTabSelection.Overview) return
        pendingDeepLinkJump = true
        selection = InsightsTabSelection.Overview
    }

    enum class PageSelectionSource { deepLink, interactive }

    enum class PageTransition { instant, animated }

    companion object {
        /** The pages beside the one that is shown are built this long after it. */
        val neighbourDelay: Duration = 600.milliseconds

        /** A page that was left goes back to its top after this, when nobody sees it any more. */
        val resetDelay: Duration = 450.milliseconds

        /** A link shows its page at once, and so does a tap across several pages: building all of them on the way would stutter. */
        fun pageScrollTransition(source: PageSelectionSource, reduceMotion: Boolean, pageDistance: Int = 1): PageTransition =
            if (source == PageSelectionSource.deepLink || reduceMotion || pageDistance > 1) PageTransition.instant else PageTransition.animated

        /** Steps between two pages; one that is not there counts as far. */
        fun pageDistance(from: InsightsTabSelection, to: InsightsTabSelection, `in`: List<InsightsTabSelection>): Int {
            val ends = listOf(`in`.indexOf(from), `in`.indexOf(to))
            return if (-1 in ends) Int.MAX_VALUE else abs(ends[1] - ends[0])
        }

        /**
         * The order to draw next. A new one is taken over where it moves no page
         * under a finger: at the very start, on the first page, or when pages only
         * joined at the end. Otherwise the old order stays, and only the pages someone
         * waits for join it, each with its group.
         */
        fun reconciledPagerOrder(
            current: List<InsightsTabSelection>, live: List<InsightsTabSelection>, settledAtOverview: Boolean, requiredTargets: List<InsightsTabSelection>,
        ): List<InsightsTabSelection> {
            if (current.isEmpty() || current == live || settledAtOverview || live.take(current.size) == current) return live
            val missing = requiredTargets.distinct().filter { it !in current && it in live }
            return if (missing.isEmpty()) current else InsightsTabSelection.categoryContiguous(current + missing)
        }
    }
}

// inlined: chartStore, chartStores: screenState, which holds the store of the chart
// inlined: mirrorSelectionIntoScroll, adoptScrolledPage, selectionForLandedPage, isPagerScrolling, pagerScrollPhaseChanged: InsightsContainerScreen.kt drives the pager and tells land
// inlined: stripSelection, passingSelection, clearPassingSelection, stripIndicator: InsightsContainerScreen.kt, read from the pager
// omitted: scrolledID, programmaticScrollTarget, programmaticScrollGeneration, clearStaleProgrammaticScroll, releaseStaleReanchor: a scroll view of iOS reports its position in between and has to be told apart from a finger; a pager here says when it rests
// omitted: reanchorAfterWidthChange: a pager here keeps its page when its width changes
// inlined: realizedMetrics, realizedSpecials: realized
// inlined: easeInOut 0.25: Follow in InsightsContainerScreen.kt
