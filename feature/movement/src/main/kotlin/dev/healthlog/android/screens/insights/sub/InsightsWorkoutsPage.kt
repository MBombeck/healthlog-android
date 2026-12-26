package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLazyBlock
import dev.healthlog.android.designsystem.HLLazyPage
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLStateContainer
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlSection
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.WorkoutListEntryDTO
import dev.healthlog.android.screens.insights.InsightsPageHead
import dev.healthlog.android.screens.insights.insightsInPager
import dev.healthlog.android.screens.workouts.WorkoutRow
import dev.healthlog.android.screens.workouts.WorkoutsEmptyState
import dev.healthlog.android.screens.workouts.WorkoutsListSummary
import dev.healthlog.android.screens.workouts.WorkoutsPagingFooter
import dev.healthlog.android.stores.WorkoutsStore
import dev.healthlog.android.util.Task
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

/** The workouts as a page of the insights: the rows of the page behind More, the newest first. The next page of the server comes one screen before the end. */
@Composable
fun InsightsWorkoutsPage(
    store: WorkoutsStore,
    openWorkout: (WorkoutListEntryDTO) -> Unit,
    /** Reads the health data of the phone now. Null where the phone has none. */
    syncHealthData: (suspend () -> Unit)? = null,
) {
    LaunchedEffect(Unit) { store.revalidateIfStale() }
    val list = rememberLazyListState()
    LaunchedEffect(list, store.currentOffset) {
        snapshotFlow { InsightsWorkoutsPage.isNearEnd(list) }.distinctUntilChanged().filter { it }.collect { store.loadNextPage() }
    }
    InsightsPageHead(onBack = null, head = { PageHeader(store, withSubtitle = false) }, pushedHead = localizedString("Workouts")) {
        HlPullToRefresh({ store.refresh() }) {
            if (store.workouts.isEmpty()) {
                HLPage {
                    if (!insightsInPager) PageHeader(store, withSubtitle = false)
                    HLStateContainer(InsightsWorkoutsPage.phase(store), skeleton = { HLSkeleton(HLSkeleton.Shape.rect, Modifier.fillMaxWidth(), height = 120.dp, cornerRadius = HLRadius.card) }, empty = { EmptyState(store, syncHealthData) }) {}
                }
            } else {
                Rows(store, list, openWorkout)
            }
        }
    }
}

object InsightsWorkoutsPage {
    /** Nothing is known before the first answer, and a failure is no empty list. */
    fun phase(store: WorkoutsStore): HLLoadPhase = when {
        store.workouts.isNotEmpty() -> HLLoadPhase.Loaded
        store.error != null && !store.isLoading -> HLLoadPhase.Error { store.refresh() }
        store.meta == null || store.isLoading -> HLLoadPhase.Loading
        else -> HLLoadPhase.Empty
    }

    /** Within one screen of the end. */
    internal fun isNearEnd(list: LazyListState): Boolean = with(list.layoutInfo) {
        isNearEnd(lastVisible = visibleItemsInfo.lastOrNull()?.index, visible = visibleItemsInfo.size, total = totalItemsCount)
    }

    fun isNearEnd(lastVisible: Int?, visible: Int, total: Int): Boolean = lastVisible != null && total > 0 && lastVisible + 1 + visible >= total
}

@Composable
private fun PageHeader(store: WorkoutsStore, withSubtitle: Boolean) = HLTabHeader(
    localizedString("Workouts"),
    subtitle = if (withSubtitle) WorkoutsListSummary.headerText(store) else null,
    titleIdentifier = "insights.page.header.title.workouts",
    subtitleAccessibilityLabel = WorkoutsListSummary.headerAccessibilityLabel(store),
    actions = HLTabHeaderActions(HLTabHeaderAction.info(InsightsSpecialPageInfo.workouts(), identifier = "insights.workouts.info")),
)

@Composable
private fun Rows(store: WorkoutsStore, list: LazyListState, openWorkout: (WorkoutListEntryDTO) -> Unit) {
    val inPager = insightsInPager
    HLLazyPage(state = list) {
        // In the pager the head is fixed and one line high; the count stands under it.
        item(key = "head") {
            HLLazyBlock(Modifier.padding(bottom = HLLayout.cardGap)) {
                if (inPager) {
                    val spoken = WorkoutsListSummary.headerAccessibilityLabel(store)
                    Text(WorkoutsListSummary.headerText(store), HLTextRole.pageSubtitle, Modifier.semantics { contentDescription = spoken })
                } else {
                    PageHeader(store, withSubtitle = true)
                }
            }
        }
        hlSection(store.workouts, key = { it.id }) { workout ->
            HLRowButton({ openWorkout(workout) }, Modifier.testTag("insights.workouts.row.${workout.id}")) { WorkoutRow(workout) }
        }
        item(key = "paging") { HLLazyBlock { WorkoutsPagingFooter(store) } }
        item(key = "sync") { HLLazyBlock { HLSyncStatusFooter(screenLoading = store.isLoading) } }
    }
}

/** With the way to the health data of the phone, where it has some. */
@Composable
private fun EmptyState(store: WorkoutsStore, syncHealthData: (suspend () -> Unit)?) {
    var isSyncing by remember { mutableStateOf(false) }
    val sync: (@Composable () -> Unit)? = syncHealthData?.let { read ->
        {
            HLButton(
                localizedString("Sync from Apple Health"), Modifier.testTag("insights.workouts.empty.sync"),
                systemImage = "heart.text.square", variant = HLButton.Variant.secondary, isLoading = isSyncing, enabled = !isSyncing,
            ) {
                isSyncing = true
                Task {
                    try {
                        read()
                        store.refresh()
                    } finally {
                        isSyncing = false
                    }
                }
            }
        }
    }
    WorkoutsEmptyState(Modifier.testTag("insights.workouts.empty"), actions = sync)
}

// omitted: hkReadiness, deviceProfile: the page is given what reads the health data, or nothing
// inlined: headerActions, pageHeader, content, subtitle, emptyState, syncFromAppleHealth: the functions above
// inlined: HLEmptyState: WorkoutsEmptyState, one for both pages
// inlined: HLCard, WorkoutDetailView, HLSpace.sm 0 of 1: the rows of a lazy card, and `openWorkout`
