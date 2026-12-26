package dev.healthlog.android.screens.custommetrics

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAsyncListErrorRow
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLazyBlock
import dev.healthlog.android.designsystem.HLLazyPage
import dev.healthlog.android.designsystem.HLLoadMoreRow
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowEdit
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.HlRowActions
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.hlSection
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.custommetrics.CustomMetricEntryDTO
import dev.healthlog.android.stores.CustomMetricsStore
import dev.healthlog.android.util.Task

/** Every value of one own metric, page by page. A deleted value is gone for good, so it asks first and offers no way back. */
@Composable
fun CustomMetricValuesScreen(store: CustomMetricsStore, metricID: String, onBack: () -> Unit) {
    var editingEntry: CustomMetricEntryDTO? by remember { mutableStateOf(null) }
    val metric = store.metric(id = metricID)
    val entries = store.entries(`for` = metricID)
    LaunchedEffect(store, metricID) {
        if (store.metric(id = metricID) == null) store.load()
        store.loadEntries(metricID)
    }
    HLNavigationPage(onBack, title = localizedString("customMetric.values.title")) {
        HlPullToRefresh(action = { store.loadEntries(metricID) }) {
            HLLazyPage {
                when {
                    metric != null && entries.isNotEmpty() -> hlSection(
                        entries, key = { it.id }, headerKey = "count",
                        header = { HLSectionHeader(localizedString("customMetric.values.count %lld", store.entryTotalByMetric[metricID] ?: entries.size)) },
                    ) { entry ->
                        val delete = HLDeleteAction.confirmed(
                            localizedString("customMetric.values.delete.confirm.title"), localizedString("customMetric.values.delete.confirm.message"),
                        ) { store.deleteEntry(metricID, entry.id) }
                        HlRowActions(delete, HLRowEdit(localizedString("customMetric.action.edit")) { editingEntry = entry }) { row ->
                            HLRowButton({ editingEntry = entry }, row.testTag("customMetric.values.row.${entry.id}")) { CustomMetricEntryRow(entry, metric) }
                        }
                    }
                    CustomMetricsListScreen.showsLoadFailure(entries.isEmpty(), store.isLoadingEntries, store.lastError) ->
                        item(key = "error") { HLLazyBlock { HlStateFreeArea { HLAsyncListErrorRow { store.loadEntries(metricID) } } } }
                    store.isLoadingEntries -> item(key = "loading") { HLLazyBlock { HLAsyncListSkeletonRows() } }
                    else -> item(key = "empty") {
                        HLLazyBlock { HlStateFreeArea { HLEmptyState("list.bullet", localizedString("customMetric.values.empty.title"), Modifier.testTag("customMetric.values.empty")) } }
                    }
                }
                if (store.hasMoreEntries(`for` = metricID)) {
                    item(key = "loadMore") {
                        HLLazyBlock {
                            HLLoadMoreRow(hasMore = true, isLoading = store.isLoadingEntries, Modifier.testTag("customMetric.values.loadMore")) { Task { store.loadMoreEntries(metricID) } }
                        }
                    }
                }
                item(key = "sync") { HLLazyBlock(Modifier.padding(top = HLSpace.sm)) { HLSyncStatusFooter(screenLoading = store.isLoadingEntries) } }
            }
        }
    }
    Sheet(editingEntry, onDismiss = { editingEntry = null }) { entry -> metric?.let { CustomMetricEntrySheet(store, it, existing = entry) } }
}

// inlined: hlSwipeDelete, HLAsyncListErrorRow: HlRowActions, and the row of the list named "error"
// inlined: hlFormRowSurface: hlSection
// inlined: hlRefresh: HlPullToRefresh around the page
