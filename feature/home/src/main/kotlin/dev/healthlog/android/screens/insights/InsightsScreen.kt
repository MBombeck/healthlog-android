package dev.healthlog.android.screens.insights

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLPageWidth
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.rememberPageScrollState
import dev.healthlog.android.models.NarrativeDTO
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.repositories.summary
import dev.healthlog.android.screens.insights.sub.InsightsOverviewBody
import dev.healthlog.android.screens.insights.sub.InsightsOverviewHeader
import dev.healthlog.android.screens.timeline.InsightsTimelineEntry
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.load
import dev.healthlog.android.stores.loadAvailability
import dev.healthlog.android.stores.measurementsStore
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HlFreshTask
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.Task
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** The overview of the insights: the scores, then the sections in the person's order. */
@Composable
fun InsightsScreen(
    container: AppContainer,
    doors: InsightsDoors,
    scrollState: ScrollState = rememberPageScrollState(),
) {
    val router = container.appRouter
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val foregroundFreshness = remember { LoadFreshness() }
    val scope = rememberCoroutineScope()
    HlFreshTask(outlivesView = true) {
        InsightsScreen.load(container)
        foregroundFreshness.stamp("narrative")
        InsightsScreen.hasArrived(container)
    }
    LifecycleResumeEffect(container) {
        container.overview.dailyBriefingStore.surfaceAppeared()
        // Once per interval at most.
        Task {
            foregroundFreshness.run("narrative") {
                InsightsScreen.loadNarrative(container)
                true
            }
        }
        onPauseOrDispose { container.overview.dailyBriefingStore.surfaceDisappeared() }
    }
    OnChange(router.insightsRootRequestCount) { _, _ -> scope.launch { if (reduceMotion) scrollState.scrollTo(0) else scrollState.animateScrollTo(0) } }

    InsightsPageHead(onBack = null, head = { InsightsOverviewHeader(container, doors) }, width = HLPageWidth.surface) {
        HlErrorBannerOverlay(container.insightsStore.error, retry = { Task { container.insightsStore.load() } }) {
            HlPullToRefresh({ InsightsScreen.refresh(container) }) {
                HLPage(Modifier.testTag("insights.page"), width = HLPageWidth.surface, scrollState = scrollState) {
                    if (!insightsInPager) InsightsOverviewHeader(container, doors)
                    InsightsOverviewBody(container, doors)
                    InsightsTimelineEntry(onOpen = doors.openTimeline)
                }
            }
        }
    }
}

object InsightsScreen {
    /** The first look: the order and the scores first, what stands further down after them. What is here already is not asked for again. */
    suspend fun load(container: AppContainer) = coroutineScope {
        val area = container.overview
        if (container.insightsStore.comprehensive == null) launch { container.insightsStore.load() }
        if (area.healthScoreStore.score == null) launch { area.healthScoreStore.load() }
        launch { area.dailyBriefingStore.refreshIfStale() }
        if (container.bodyData.measurementsStore.recent.isEmpty()) launch { container.bodyData.measurementsStore.load() }
        launch { loadNarrative(container) }
        coroutineScope {
            launch { area.insightsLayoutStore.load() }
            launch { area.derivedInsightsStore.load() }
        }
        if (container.moodStore.entries.isEmpty()) launch { container.moodStore.load() }
        if (area.dashboardStore.summary == null) launch { area.dashboardStore.load() }
        if (container.insightsTargetsStore.response == null) launch { container.insightsTargetsStore.load() }
        if (area.rhythmEventsStore.response == null) launch { area.rhythmEventsStore.load() }
        if (area.correlationsDiscoveryStore.response == null) launch { area.correlationsDiscoveryStore.load() }
        if (!area.clinicalSignalsStore.hasSettledOnce) launch { area.clinicalSignalsStore.load() }
        launch { area.dismissedHintsStore.refresh() }
    }

    /** The pull on the page: everything it shows, the newest there is. It writes no briefing, that is the button's. */
    suspend fun refresh(container: AppContainer) = coroutineScope {
        val area = container.overview
        launch { container.insightsStore.load() }
        launch { area.dailyBriefingStore.load(force = true) }
        launch { area.healthScoreStore.refresh() }
        launch { container.bodyData.measurementsStore.load(force = true) }
        launch { container.bodyData.measurementsStore.loadAvailability() }
        launch { container.moodStore.load() }
        launch { area.dashboardStore.refresh(force = true) }
        launch { container.insightsTargetsStore.refresh() }
        launch { area.insightsLayoutStore.refresh() }
        launch { area.rhythmEventsStore.refresh() }
        launch { area.derivedInsightsStore.refresh() }
        launch { area.correlationsDiscoveryStore.refresh() }
        launch { area.clinicalSignalsStore.refresh() }
        launch { area.narrativeStore.refresh(locale = AppLanguage.current.serverCode) }
        Unit
    }

    /** The review of the week. One that settled without a text is asked for once more. */
    suspend fun loadNarrative(container: AppContainer) {
        val store = container.overview.narrativeStore
        val settledWithoutText = store.hasSettled(NarrativeDTO.Period.week) && store.narrative(NarrativeDTO.Period.week) == null
        store.load(NarrativeDTO.Period.week, locale = AppLanguage.current.serverCode, force = settledWithoutText)
    }

    /** Whether every read brought something or an answer. */
    fun hasArrived(container: AppContainer): Boolean {
        val area = container.overview
        val measurements = container.bodyData.measurementsStore
        return LoadFreshness.arrived(
            container.insightsStore.error.takeIf { container.insightsStore.comprehensive == null },
            area.healthScoreStore.error.takeIf { area.healthScoreStore.score == null },
            measurements.error.takeIf { measurements.recent.isEmpty() },
            container.moodStore.error.takeIf { container.moodStore.entries.isEmpty() },
            area.dashboardStore.error.takeIf { area.dashboardStore.summary == null },
            container.insightsTargetsStore.error.takeIf { container.insightsTargetsStore.response == null },
            area.rhythmEventsStore.error.takeIf { area.rhythmEventsStore.response == null },
        )
    }
}

// inlined: overviewHeader, scrollBody, loadOverviewNarrative: InsightsOverviewHeader, the page and loadNarrative
// inlined: coachLaunch, aiSurfacesVisible, AskCoachSheet: the shell has the one sheet of the coach
// omitted: coachZoom: a sheet comes from below
// omitted: showCustomize: the shell opens the page, see InsightsDoors
// inlined: SettingsInsightsCustomizationScreen: openCustomization of InsightsDoors
// omitted: hlBeside: a wide window; the phone has one column
// omitted: hlZoomTransition, easeInOut 0.25: pages are pushed as everywhere on Android
