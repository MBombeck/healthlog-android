package dev.healthlog.android.screens.insights

import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.LocalPageVisit
import dev.healthlog.android.designsystem.LocalScrollsToTop
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.settings.sub.SettingsInsightsCustomizationScreen
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.loadAvailability
import dev.healthlog.android.stores.workoutsStore
import dev.healthlog.android.util.HlFreshTask
import dev.healthlog.android.util.LoadFreshness
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow

object InsightsContainerScreen {
    /** The pages these kinds open: each its own, and the second measure of the variability that of the first. */
    fun pageKinds(`for`: Set<MetricKind>): Set<MetricKind> = if (MetricKind.hrvRMSSD in `for`) `for` + MetricKind.hrv else `for`
}

/**
 * The tab of the insights: the overview, a page for every metric and the pages
 * that show more than one, side by side under one strip. A swipe goes to the
 * next page, a pill to any of them.
 */
@Composable
fun InsightsContainerScreen(
    container: AppContainer,
    doors: InsightsDoors,
    /** Where a metric page leads. */
    routes: @Composable (MetricKind) -> InsightsMetricRoutes,
    /** The pages of more than one metric, from their own modules. */
    specialPage: @Composable (InsightsSpecialPage) -> Unit,
    model: InsightsPagerModel = rememberPageStore("insights") { InsightsPagerModel() },
) {
    val ordering = remember(container, model) { InsightsOrdering(container, model) }
    val chrome = remember { InsightsChromeMetrics() }
    val live = ordering.liveOrderedSelections
    val order = model.pagerOrder.ifEmpty { live }
    val pager = rememberPagerState(order.indexOf(model.selection).coerceAtLeast(0)) { order.size }
    val indicator = remember(pager) { InsightsStripIndicatorModel { pager.currentPage + pager.currentPageOffsetFraction } }
    // A tap or a link moves the pager, not a finger.
    var isDriven by remember { mutableStateOf(false) }
    var customizes by rememberSaveable { mutableStateOf(false) }
    val recovery = container.overview.recoveryInsightsStore
    val blocked = ordering.moduleDisabledMetricKinds

    Latches(model, ordering)
    LaunchedEffect(live) { model.reconcilePagerOrder(live, isAtRest = !pager.isScrollInProgress) }
    LaunchedEffect(order) {
        model.returnToOverviewIfGone(order)
        // A link that came before its page.
        model.tryApplyStagedMetric(ordering.liveOrderedSelections)
    }
    val router = container.appRouter
    LaunchedEffect(router.insightsRootRequestCount) { model.returnToRootIfRequested(router) }
    LaunchedEffect(router.insightsMetricRequestCount) { model.stageDeepLink(router, ordering) }
    LaunchedEffect(recovery.hasSettledOnce) { if (recovery.hasSettledOnce) model.abandonStagedCategoryIfEmpty(InsightsMetricCategory.recovery, ordering.liveOrderedSelections) }
    Follow(model, pager, order, indicator, onDrive = { isDriven = it })
    Lands(model, pager, order, isDriven) { ordering.liveOrderedSelections }
    LaunchedEffect(model.selection) {
        model.realizeWindow(model.selection, order, neighbours = false)
        delay(InsightsPagerModel.neighbourDelay)
        model.realizeWindow(model.selection, order)
    }
    val resolution = WarmReads(container, model, ordering)

    // While a finger moves the pager, the page it passes; built when it was not yet.
    val shown by remember(pager, order) { derivedStateOf { if (pager.isScrollInProgress && !isDriven) order.getOrNull(pager.currentPage) ?: model.selection else model.selection } }
    LaunchedEffect(shown) { model.realizeWindow(shown, order, neighbours = false) }

    Box(Modifier.fillMaxSize().background(HLSurface.primary)) {
        CompositionLocalProvider(LocalInsightsChrome provides chrome) {
            HorizontalPager(pager, beyondViewportPageCount = 1, key = { order[it].tabStripPillIdentifier }) { index ->
                val page = order.getOrNull(index) ?: return@HorizontalPager
                PagerPage(page, model) {
                    when (page) {
                        InsightsTabSelection.Overview -> InsightsScreen(container, doors)
                        is InsightsTabSelection.Metric -> {
                            val kind = recovery.displayKind(`for` = page.kind, blocked = blocked)
                            key(kind) {
                                InsightsMetricScreen(
                                    model.screenState(kind) { InsightsMetricScreenState(kind, container.makeChartDetailStore(kind), InsightsMetricServices(container)) }, routes(kind),
                                )
                            }
                        }
                        is InsightsTabSelection.Special -> specialPage(page.page)
                    }
                }
            }
        }
        InsightsPinnedStrip(chrome) {
            InsightsMetricTabStrip(
                shown, order, indicator,
                onPillTap = model::select,
                onCustomize = { customizes = true },
                availabilityNote = InsightsAvailabilityStatement.statement(`for` = resolution, latchedKindsAreEmpty = model.seenKinds.isEmpty() && ordering.liveAvailableKinds.isEmpty())?.text,
                hrvShownAs = recovery.displayKind(`for` = MetricKind.hrv, blocked = blocked),
            )
        }
    }
    Sheet(customizes, onDismiss = { customizes = false }) {
        // Every change counts at once, so the bar says "Done".
        HLSheetScaffold(localizedString("Customize tab strip"), action = HLSheetAction.done { customizes = false }) { SettingsInsightsCustomizationScreen(container) }
    }
}

/** What was there once stays there for this session. */
@Composable
private fun Latches(model: InsightsPagerModel, ordering: InsightsOrdering) {
    val kinds = ordering.liveAvailableKinds
    val specials = ordering.liveAvailableSpecials
    val recovery = ordering.liveRecoveryKinds
    LaunchedEffect(kinds) { model.mergeSeenKinds(kinds) }
    LaunchedEffect(specials) { model.mergeSeenSpecials(specials) }
    LaunchedEffect(recovery) { model.mergeSeenRecoveryKinds(recovery) }
}

/** The pager goes to the page that was chosen. */
@Composable
private fun Follow(model: InsightsPagerModel, pager: PagerState, order: List<InsightsTabSelection>, indicator: InsightsStripIndicatorModel, onDrive: (Boolean) -> Unit) {
    val reduceMotion = LocalAccessibilityReduceMotion.current
    LaunchedEffect(model.selection) {
        val source = if (model.pendingDeepLinkJump) InsightsPagerModel.PageSelectionSource.deepLink else InsightsPagerModel.PageSelectionSource.interactive
        model.pendingDeepLinkJump = false
        val target = order.indexOf(model.selection)
        if (target < 0) return@LaunchedEffect
        // Already there: the jump that led here may have been called off before the capsule could follow.
        if (target == pager.currentPage && !pager.isScrollInProgress) return@LaunchedEffect indicator.travel()
        val distance = InsightsPagerModel.pageDistance(from = order.getOrElse(pager.currentPage) { model.selection }, to = model.selection, `in` = order)
        onDrive(true)
        try {
            if (InsightsPagerModel.pageScrollTransition(source, reduceMotion, distance) == InsightsPagerModel.PageTransition.animated) {
                pager.animateScrollToPage(target, animationSpec = tween(250, easing = EaseInOut))
            } else {
                if (!reduceMotion) indicator.hold(before = target)
                pager.scrollToPage(target)
            }
        } finally {
            onDrive(false)
        }
        indicator.travel()
    }
}

/** A swipe that has come to rest chooses its page. */
@Composable
private fun Lands(model: InsightsPagerModel, pager: PagerState, order: List<InsightsTabSelection>, isDriven: Boolean, live: () -> List<InsightsTabSelection>) {
    val pages by rememberUpdatedState(order)
    val driven by rememberUpdatedState(isDriven)
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage.takeUnless { pager.isScrollInProgress } }.collect { index ->
            val page = index?.let(pages::getOrNull)
            if (page != null && !driven && page != model.selection) model.land(on = page, live = live())
        }
    }
}

/** The reads that light further pills. All but the first wait until the page is there. */
@Composable
private fun WarmReads(container: AppContainer, model: InsightsPagerModel, ordering: InsightsOrdering): InsightsAvailabilityStatement.Resolution {
    var resolution by remember { mutableStateOf(InsightsAvailabilityStatement.Resolution.pending) }
    HlFreshTask {
        resolution = InsightsAvailabilityStatement.Resolution.pending
        val published = container.bodyData.measurementsStore.loadAvailability()
        resolution = if (published) InsightsAvailabilityStatement.Resolution.resolved else InsightsAvailabilityStatement.Resolution.unresolved
        published
    }
    HlFreshTask(outlivesView = true) {
        delay(warmDelay)
        val store = container.moodStore
        if (store.entries.isEmpty()) store.load()
        if (store.error == null) model.settleSpecial(InsightsSpecialPage.mood, ordering)
        store.entries.isNotEmpty() || LoadFreshness.arrived(store.error)
    }
    HlFreshTask(outlivesView = true) {
        delay(warmDelay)
        val store = container.medicationsStore
        if (store.medications.isEmpty()) store.load()
        if (store.error == null) model.settleSpecial(InsightsSpecialPage.medications, ordering)
        store.medications.isNotEmpty() || LoadFreshness.arrived(store.error)
    }
    HlFreshTask(outlivesView = true) {
        delay(warmDelay)
        val store = container.workoutsStore
        if (store.workouts.isEmpty()) store.load()
        store.workouts.isNotEmpty() || LoadFreshness.arrived(store.error)
    }
    HlFreshTask(outlivesView = true) {
        delay(warmDelay)
        val store = container.overview.recoveryInsightsStore
        if (store.family == null) store.load()
        !store.loadFailed
    }
    HlFreshTask(outlivesView = true) {
        delay(warmDelay)
        val store = container.overview.ecgStore
        if (store.list == null) store.load()
        if (store.list != null) model.settleSpecial(InsightsSpecialPage.ecg, ordering)
        !store.loadFailed
    }
    return resolution
}

private val warmDelay = 500.milliseconds

/** A page and its place: a tap on its pill brings it to its top, and so does leaving it. */
@Composable
private fun PagerPage(page: InsightsTabSelection, model: InsightsPagerModel, content: @Composable () -> Unit) {
    val isActive = page == model.selection
    val toTop = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    OnChange(model.activePageRetapCount) { _, _ -> if (isActive) toTop.tryEmit(Unit) }
    LaunchedEffect(isActive) {
        if (isActive) return@LaunchedEffect
        delay(InsightsPagerModel.resetDelay)
        toTop.emit(Unit)
    }
    DisposableEffect(page) { onDispose { model.noteLeft(page) } }
    val visit = remember { model.visit(of = page) }
    val shell = LocalScrollsToTop.current
    CompositionLocalProvider(LocalInsightsPageIsActive provides isActive, LocalPageVisit provides visit, LocalScrollsToTop provides toTop) {
        if (isActive) LaunchedEffect(shell) { shell.collect { model.select(InsightsTabSelection.Overview) } }
        Box(Modifier.fillMaxSize().testTag(identifier(page))) { if (page in model.realized) content() else Spacer(Modifier.fillMaxSize()) }
    }
}

private fun identifier(page: InsightsTabSelection): String = when (page) {
    InsightsTabSelection.Overview -> "insights.page.overview"
    is InsightsTabSelection.Metric -> "insights.page.${page.kind.rawValue}"
    is InsightsTabSelection.Special -> "insights.page.${page.page.name}"
}

// inlined: pagerView, page, metricPage, unbuiltPage, InsightsBuiltOverviewPage, InsightsBuiltMetricPage: the pager above; the names of the pages are the "insights.page" tags
// inlined: afterFirstScreen: warmDelay
// omitted: hlShellCaptureItem: the plus in the bar of an iPad
// omitted: InsightsRoute: the shell holds the destinations of the stack
// inlined: layoutStore, recoveryStore: InsightsOrdering and WarmReads read them from the container
// inlined: InsightsChromeStrip, InsightsPinnedStrip: InsightsMetricTabStrip.kt
// inlined: TimelineScreen: openTimeline of InsightsDoors
// omitted: InsightsPagedScroll: each page of the pager keeps its own scroll state
// inlined: InsightsBuiltOverviewPage, InsightsBuiltMetricPage: PagerPage
