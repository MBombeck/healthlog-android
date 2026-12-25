package dev.healthlog.android.screens.insights.sub

import androidx.compose.runtime.Composable
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.insights.InsightsDoors
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.Task

/** The relationships in the person's data, worked out by the server without AI. */
@Composable
fun InsightsCorrelationsSlot(container: AppContainer, doors: InsightsDoors) {
    if (!InsightsOverviewGate.isVisible(InsightsOverviewDataSlot.correlations, container.moduleGate)) return
    val store = container.overview.correlationsDiscoveryStore
    InsightsCorrelationsDiscoveryBlock(
        pairs = store.presentable,
        pairsTested = store.response?.pairsTested ?: 0,
        dismissedPairs = store.dismissedPairs,
        onSetDismissed = { pair, dismissed -> Task { store.setDismissed(dismissed, pair) } },
        pendingIDs = store.pendingIDs,
        actionError = store.actionError,
        onSelectMetric = { if (it == MetricKind.mood) doors.openMood() else doors.openMetric(it) },
        loadFailed = store.loadFailed,
        onRetry = { store.refresh() },
    )
}
