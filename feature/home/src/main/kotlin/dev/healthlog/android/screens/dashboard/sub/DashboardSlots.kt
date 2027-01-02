package dev.healthlog.android.screens.dashboard.sub

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLEmptyValuesRow
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.LocalHlPageContentWidth
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.reorder.TileGridEmptyState
import dev.healthlog.android.models.DashboardSummary
import dev.healthlog.android.models.DashboardWidgetId
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.rowPinnedIds
import dev.healthlog.android.models.shortDisplayName
import dev.healthlog.android.repositories.compliance
import dev.healthlog.android.repositories.summary
import dev.healthlog.android.screens.dashboard.ComplianceRingCard
import dev.healthlog.android.screens.dashboard.DashboardDoors
import dev.healthlog.android.screens.dashboard.DashboardEmptyValues
import dev.healthlog.android.screens.dashboard.DashboardIntakeSignature
import dev.healthlog.android.screens.dashboard.DashboardMetricOrdering
import dev.healthlog.android.screens.dashboard.DashboardMetricsSectionState
import dev.healthlog.android.screens.dashboard.DashboardTileRow
import dev.healthlog.android.screens.dashboard.HighlightInsightCard
import dev.healthlog.android.screens.dashboard.MetricsGrid
import dev.healthlog.android.screens.dashboard.MetricsGridContext
import dev.healthlog.android.screens.dashboard.SkeletonContent
import dev.healthlog.android.screens.dashboard.tiles.DashboardPulseTileSource
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.DashboardLayoutStore
import dev.healthlog.android.stores.DashboardStore
import dev.healthlog.android.stores.derivedTodayIntakes
import dev.healthlog.android.stores.todayState
import dev.healthlog.android.util.Task
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** The line that says when the server was last asked. This is the one page that keeps it once all is settled. */
@Composable
fun DashboardSyncFooterHost(store: DashboardStore, modifier: Modifier = Modifier) =
    HLSyncStatusFooter(screenLoading = store.isLoading, scope = HLSyncStatusFooter.Scope.today, modifier = modifier)

/** The hint of the day and the ring of the doses, in the column of the day. */
@Composable
fun DashboardMetricsLead(container: AppContainer, onShowIntakes: () -> Unit) {
    val summary = container.overview.dashboardStore.summary ?: return
    HighlightInsightCard(summary.highlightInsight)
    val layoutStore = container.overview.dashboardLayoutStore
    // A hidden card at the top names nothing, so the ring stands then.
    val heroNames = layoutStore.todayCardVisible && ComplianceRingCard.heroNamesMedications(container.overview.dailyDigestStore.digest)
    val isShown = ComplianceRingCard.isShown(
        tileVisible = DashboardMetricOrdering.medicationsTileVisible(layoutStore),
        medicationsOn = container.moduleGate.isEnabled(ModuleKey.medications),
        homeD = ServerFeatureKeys.isOpen(ServerFeatureKey.dailyAsks),
        heroNamesMedications = heroNames,
    )
    // The doses of an earlier day say nothing about today's.
    if (!isShown || container.overview.dashboardStore.showsEarlierDay) return
    val medications = container.medicationsStore
    val today = medications.todayState
    ComplianceRingCard(
        ComplianceRingCard.snapshot(summary = summary.compliance, state = today),
        medications,
        openToday = ComplianceRingCard.openToday(state = today),
        scheduledTodayAt = container.overview.dailyBriefingStore.snapshotBriefing?.scheduledTodayAt,
        openDoses = ComplianceRingCard.openDoseSlots(medications.derivedTodayIntakes),
        onTap = onShowIntakes,
    )
}

/** The tiles, what they need to be chosen by, and the way to choose them. */
@Composable
fun DashboardMetricsHost(container: AppContainer, doors: DashboardDoors, onTap: (MetricKind) -> Unit) {
    val area = container.overview
    val store = area.dashboardStore
    val medicationsStore = container.medicationsStore
    // On the host and not on the card of the doses, which is not there while nothing is counted: the first dose must bring it in.
    OnChange(DashboardIntakeSignature(medicationsStore)) { old, new ->
        if (DashboardIntakeSignature.shouldRefreshSummary(from = old, to = new)) Task { store.refresh(force = true) }
    }
    val summary = store.summary
    if (summary == null) {
        // A summary that failed is the banner at the top with its way to try again, not a second message and no endless outline.
        // Without a connection a request waits a minute for one: that is no loading either, and the card at the top says so.
        val hasFailed = store.error != null || !container.backendAvailability.isOnline
        val state = DashboardMetricsSectionState.resolve(hasSummary = false, hasError = hasFailed, isLoading = store.isLoading && !hasFailed)
        if (state != DashboardMetricsSectionState.error) SkeletonContent()
        return
    }
    if (!tilesAreSettled(container)) return SkeletonContent()
    Tiles(container, summary, doors, onTap)
}

/**
 * Which tiles stand, in which order and with which arrow comes from three more
 * reads. Drawn before them the tiles stood in the standard order for a moment
 * and then changed places. They wait for them, but not for long, and not
 * without a connection.
 */
@Composable
private fun tilesAreSettled(container: AppContainer): Boolean {
    val layoutStore = container.overview.dashboardLayoutStore
    var waited by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(tilePatience)
        waited = true
    }
    val isHere = layoutStore.lastUpdatedAt != null && container.overview.dailyBriefingStore.snapshotBriefing != null &&
        container.insightsStore.run { comprehensive != null || error != null }
    return waited || isHere || !container.backendAvailability.isOnline
}

private val tilePatience = 1.5.seconds

@Composable
private fun Tiles(container: AppContainer, summary: DashboardSummary, doors: DashboardDoors, onTap: (MetricKind) -> Unit) {
    val area = container.overview
    val store = area.dashboardStore
    val layoutStore = area.dashboardLayoutStore
    val snapshot = area.dailyBriefingStore.snapshotBriefing
    val digest = container.insightsStore.comprehensive?.digest
    val contentWidth = LocalHlPageContentWidth.current() ?: 0.dp
    val capacity = DashboardTileRow.capacity(width = contentWidth, dynamicTypeSize = LocalDynamicTypeSize.current)
    val sumsUpEmpty = HLEmptyValuesRow.stands(contentWidth)
    var expandedChoice by remember { mutableStateOf<Boolean?>(null) }
    var expandedTaps by remember { mutableIntStateOf(0) }

    val ordering = DashboardMetricOrdering(store, layoutStore, container.moduleGate, area.recoveryInsightsStore.family)
    val savedTileOrder = ServerFeatureKeys.isOpen(ServerFeatureKey.dashboardSavedTileOrder)
    val slots = DashboardTileRow.ordered(
        ordering.orderedSlots(summary.metrics, digest),
        widgetId = { DashboardWidgetId.id(forMetricKind = it.layoutKind) },
        serverOrder = snapshot?.tileOrder,
        pinnedIds = DashboardTileRow.livePinnedIds(layoutStore.layout.rowPinnedIds, savedTileOrder),
    )
    val shape = DashboardTileRow.shape(hasServerOrder = snapshot?.tileOrder != null, homeD = ServerFeatureKeys.isOpen(ServerFeatureKey.dailyAsks))
    val chosenCharts = if (shape == DashboardTileRow.Shape.rowAndCharts) ordering.chartSlots(summary.metrics, digest) else emptyList()
    val visible = DashboardEmptyValues.standing(slots, states = store.metricStates, isSummedUp = sumsUpEmpty).map { it.metric }
    val charts = DashboardEmptyValues.standing(chosenCharts, states = store.metricStates, isSummedUp = sumsUpEmpty)
    // Counted with the ones the grid lets go once it knows they are empty.
    val missing = if (sumsUpEmpty) {
        DashboardEmptyValues.missing(ordering.orderedSlots(summary.metrics, digest, includingEmpty = true) + chosenCharts, states = store.metricStates)
    } else {
        emptyList()
    }
    val expanded = DashboardTileRow.offersAllValues(shape) && (expandedChoice ?: layoutStore.tilesExpanded)
    val shown = DashboardTileRow.shownTiles(visible, shape, capacity, expanded)
    if (slots.isEmpty() && chosenCharts.isEmpty()) return EmptyMetricsState(layoutStore, doors)

    val context = MetricsGridContext(store.metricStates, digest, container.insightsTargetsStore.response, snapshot, container.settingsStore.unitPreferences)
    val layoutKinds = { of: List<DashboardPulseTileSource.Slot> -> of.associate { it.metric.kind to it.layoutKind } }
    if (visible.isNotEmpty()) {
        MetricsGrid(
            shown, context, layoutStore, container.undoCoordinator, Modifier.testTag("dashboard.tiles"),
            layoutKinds = layoutKinds(slots),
            rowPinning = DashboardTileRow.offersRowPin(shape, savedTileOrder),
            closedRowColumns = DashboardTileRow.gridColumns(shape, capacity, shownCount = shown.size, expanded = expanded),
            onTap = onTap,
        )
        if (DashboardTileRow.offersAllValues(shape) && DashboardTileRow.offersAllValues(count = visible.size, capacity = capacity)) {
            HLLinkButton(localizedString("All values"), Modifier.testTag("dashboard.tiles.allValues"), isExpanded = expanded) {
                val next = !expanded
                expandedTaps += 1
                val tap = expandedTaps
                expandedChoice = next
                Task {
                    layoutStore.setTilesExpanded(next)
                    // The store has the word again, unless another tap came in between.
                    if (tap == expandedTaps) expandedChoice = null
                }
            }
        }
    }
    if (missing.isNotEmpty()) HLEmptyValuesRow(missing.map { it.shortDisplayName }, onLog = doors.openCapture)
    if (charts.isNotEmpty()) {
        MetricsGrid(
            charts.map { it.metric }, context, layoutStore, container.undoCoordinator, Modifier.testTag("dashboard.charts"),
            layoutKinds = layoutKinds(charts), rowPinning = !savedTileOrder, onTap = onTap,
        )
    }
    DashboardQuickActionsFooter(onShowCustomize = doors.openCustomization)
}

@Composable
private fun EmptyMetricsState(layoutStore: DashboardLayoutStore, doors: DashboardDoors) {
    if (DashboardMetricOrdering.hasUserHiddenAllMetricTiles(layoutStore)) return TileGridEmptyState(onAddTiles = doors.openCustomization)
    HLEmptyState(
        "heart.text.square", localizedString("No data yet"), Modifier.testTag("dashboard.noDataEmptyState"),
        actions = { HLButton(localizedString("Capture first value"), systemImage = "plus", variant = HLButton.Variant.secondary, action = doors.openCapture) },
    )
}
// inlined: Part, lead, tiles, tilesWithRefresh, metricsGrid, standing, missingKinds, layoutKinds, orderedSlots, orderedChartSlots, allValuesLink, SummingWidthMeasure: the two hosts and the width of the page
// omitted: TodayStack, TodayStackLayout, placementOrder: from 736 points on the iPad shows the tiles before the cards; a phone never gets there, so the page is one column
// inlined: cards, head, part: the column of DashboardScreen
// inlined: onRequestCapture: openCapture of the doors
// omitted: allowsMotion, matchedNamespace, zoomNamespace: a tile opens on another tab, so nothing flies between the two
