package dev.healthlog.android.screens.insights

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.HlFreshTask
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.Task

/** Once when the page first appears, and again when the metric, the period or the source changes. */
@Composable
fun InsightsMetricLoadTask(store: ChartDetailStore, freshness: LoadFreshness) = HlFreshTask(store.queryKey, freshness) {
    store.load()
    LoadFreshness.arrived(store.error)
}
// inlined: body: the signpost of the measuring tools of iOS

/** The app comes back to the front with this page on screen. The first appearance is no return. From `InsightsStripVisibility.swift`. */
@Composable
internal fun InsightsForegroundReload(reload: suspend () -> Unit) {
    val current by rememberUpdatedState(reload)
    val seen = remember { booleanArrayOf(false) }
    // Of the pages of the pager only the one in front reads again.
    val isShown by rememberUpdatedState(!insightsInPager || LocalInsightsPageIsActive.current)
    LifecycleResumeEffect(Unit) {
        if (seen[0] && isShown) Task { current() }
        seen[0] = true
        onPauseOrDispose { }
    }
}
