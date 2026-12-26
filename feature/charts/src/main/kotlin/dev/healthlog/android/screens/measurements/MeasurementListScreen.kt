package dev.healthlog.android.screens.measurements

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLazyBlock
import dev.healthlog.android.designsystem.HLLazyPage
import dev.healthlog.android.designsystem.HLLoadMoreRow
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLSearchField
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextLink
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HlBottomBar
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.hlSection
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.canonicalValue
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.unitLabel
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.stores.MeasurementsStore
import dev.healthlog.android.stores.bulkDelete
import dev.healthlog.android.stores.delete
import dev.healthlog.android.stores.noteCorrectionSettled
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** What the page opens. */
class MeasurementListRoutes(
    val onBack: () -> Unit,
    /** The form for this metric. */
    val logMeasurement: () -> Unit,
    /** The access to the health data of the phone. Null where the phone has none; then nothing points there. */
    val openHealthAccess: (() -> Unit)? = null,
)

/** The `@State` of the page. It lives as long as the page is on the stack. */
class MeasurementListModel(val kind: MetricKind, internal val repo: MeasurementsRepository, internal val store: MeasurementsStore, private val units: () -> UnitPreferences) {
    internal var rows by mutableStateOf(MeasurementListRows(emptyList(), null))
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    private var lastLoadedAt: Instant? = null
    var searchText by mutableStateOf("")

    /** What is searched for: the text of the field, once somebody has stopped typing. */
    internal var settledSearchText by mutableStateOf("")

    /** Null for all of them. */
    var selectedSource: MeasurementSource? by mutableStateOf(null)
    var valueMinText by mutableStateOf("")
    var valueMaxText by mutableStateOf("")
    internal var showValueRange by mutableStateOf(false)
    var dateFrom: Instant? by mutableStateOf(null)
    var dateTo: Instant? by mutableStateOf(null)
    internal var showDateRange by mutableStateOf(false)
    internal var pageLimit by mutableIntStateOf(initialPageLimit)
        private set
    internal var isLoadingMore by mutableStateOf(false)
        private set

    /** A wider page brought no more rows: the server has none. */
    private var reachedEnd by mutableStateOf(false)
    internal var expandedSummaryIDs: Set<String> by mutableStateOf(emptySet())
    internal var editing: Measurement? by mutableStateOf(null)
    var isSelecting by mutableStateOf(false)
        private set
    internal var selection: Set<String> by mutableStateOf(emptySet())

    val measurements: List<Measurement> get() = rows.measurements

    fun select(on: Boolean) {
        isSelecting = on
        if (!on) selection = emptySet()
    }

    internal fun toggle(id: String) {
        expandedSummaryIDs = if (id in expandedSummaryIDs) expandedSummaryIDs - id else expandedSummaryIDs + id
    }

    // MARK: - Loading

    /** With the page not empty and younger than a minute there is nothing to ask. */
    suspend fun loadIfStale() {
        val isStale = lastLoadedAt?.let { HLClock.now().timeIntervalSince(it) >= 60 } ?: true
        if (measurements.isEmpty() || isStale) load()
    }

    suspend fun load() {
        isLoading = true
        try {
            val page = repo.recent(kind = kind, limit = pageLimit).ifEmpty { seriesFallbackRows() }
            show(page)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: HLError) {
            // The chart has another way to its readings; so does the list before it says that it failed.
            val fallback = seriesFallbackRows()
            if (fallback.isEmpty()) error = failure else show(fallback)
        } finally {
            isLoading = false
        }
    }

    private fun show(page: List<Measurement>) {
        rows = rows.copy(measurements = page)
        lastLoadedAt = HLClock.now()
        error = null
    }

    /** A page that came back full, below the ceiling. A short one proves that there is no more. */
    val canLoadMore: Boolean
        get() = !reachedEnd && !isLoading && measurements.isNotEmpty() && measurements.size >= pageLimit && pageLimit < maxPageLimit

    suspend fun loadMore() {
        if (isLoadingMore || !canLoadMore) return
        isLoadingMore = true
        try {
            val before = measurements.size
            pageLimit = minOf(pageLimit + pageStep, maxPageLimit)
            load()
            if (measurements.size <= before) reachedEnd = true
        } finally {
            isLoadingMore = false
        }
    }

    /** The server's own page of the chosen source: the page that is here ends with the newest rows, and those of a quiet source may lie behind it. */
    internal suspend fun loadSourceFiltered() {
        val source = selectedSource
        val page = if (source == null) {
            null
        } else {
            try {
                repo.recent(kind = kind, source = source).ifEmpty { null }
            } catch (failure: HLError) {
                HLLog.api.warning("MeasurementList: sourceEq fetch failed for ${kind.rawValue}: ${failure.logLabel}")
                null
            }
        }
        rows = rows.copy(sourceFiltered = page)
    }

    // MARK: - Filtering

    /** The bounds are typed in the unit of the account, the rows are canonical. */
    internal fun computeFiltered(): List<Measurement> {
        fun bound(text: String) = LocaleDecimalParser.parse(text)?.let { units().canonicalValue(fromDisplayed = it, kind = kind) }
        val page = rows.sourceFiltered?.takeIf { selectedSource != null } ?: measurements
        return MeasurementListFilter.apply(page, selectedSource, settledSearchText, bound(valueMinText), bound(valueMaxText), dateFrom, dateTo)
    }

    // MARK: - Changes

    internal fun apply(edit: Measurement) {
        rows = rows.apply(edit)
    }

    internal suspend fun performDelete(measurement: Measurement) {
        val snapshot = rows
        rows = rows.remove(setOf(measurement.id))
        if (!store.delete(measurement) && storeRolledBack(store.error)) rows = snapshot
    }

    internal suspend fun performBulkDelete() {
        val targets = (rows.sourceFiltered.orEmpty() + measurements).filter { it.id in selection }.distinctBy { it.id }
        if (targets.isEmpty()) return
        val snapshot = rows
        rows = rows.remove(selection)
        select(on = false)
        if (!store.bulkDelete(targets) && storeRolledBack(store.error)) rows = snapshot
    }

    companion object {
        const val initialPageLimit = 400
        const val pageStep = 400

        /** Beyond this a list is the wrong tool; the chart and the export are there. */
        const val maxPageLimit = 4000

        /** A deletion that waits in the outbox answers "no" too, and its rows stay gone. */
        internal fun storeRolledBack(error: HLError?): Boolean = error?.shouldPersistToOutbox != true
    }
}

/** Every reading of one metric: the last days one by one, older weeks and months as one row that opens. */
@Composable
fun MeasurementListScreen(model: MeasurementListModel, units: UnitPreferences, routes: MeasurementListRoutes) {
    val measurements = model.measurements
    val list = rememberLazyListState()
    model.Loads()
    val title = model.kind.displayName
    val actions = if (measurements.isEmpty()) HLTabHeaderActions.none else HLTabHeaderActions(HLTabHeaderAction.select(model.isSelecting, model::select, "measurements.list.select"))
    // One content in both forms: the list keeps its place when the bar comes and goes.
    val currentUnits by rememberUpdatedState(units)
    val currentRoutes by rememberUpdatedState(routes)
    val content = remember(model) { movableContentOf { model.Content(list, currentUnits, currentRoutes) } }
    HlDeleteConfirmation {
        HLNavigationPage(routes.onBack, title = title, actions = actions) {
            HlErrorBannerOverlay(model.error, retry = { Task { model.load() } }) {
                if (model.isSelecting) HlBottomBar(bar = { model.BulkDeleteBar() }) { content() } else content()
            }
        }
    }
    Sheet(model.editing, onDismiss = { model.editing = null }) { reading ->
        EditMeasurementSheet(reading, model.repo, units, onSettled = model.store::noteCorrectionSettled) { updated ->
            model.apply(edit = updated)
            model.editing = null
        }
    }
}

@Composable
private fun MeasurementListModel.Loads() {
    LaunchedEffect(this) { loadIfStale() }
    LaunchedEffect(selectedSource) { loadSourceFiltered() }
    // A quarter of a second after the last key; an emptied field at once.
    LaunchedEffect(searchText) {
        if (searchText.isNotEmpty()) delay(250.milliseconds)
        settledSearchText = searchText
    }
    // Not on the store's first change: that one fires before the request, and the cache it would read brings a deleted row back.
    OnChange(store.settledWrites) { _, _ -> load() }
}

@Composable
private fun MeasurementListModel.Content(list: LazyListState, units: UnitPreferences, routes: MeasurementListRoutes) {
    if (isLoading && measurements.isEmpty()) return MeasurementListSkeletonContent()
    val filtered = remember(rows, selectedSource, settledSearchText, valueMinText, valueMaxText, dateFrom, dateTo, units) { computeFiltered() }
    val groups = remember(filtered) { MeasurementBucketing.groups(MeasurementBucketing.sections(filtered)) }
    val sources = remember(measurements) { MeasurementListFilter.availableSources(measurements) }
    HlPullToRefresh(action = { load() }) {
        HLLazyPage(state = list) {
            if (measurements.isNotEmpty()) filterSections(this@Content, sources, units)
            when {
                // "No measurements yet" would be a guess while the server has not answered; the banner says what is known.
                measurements.isEmpty() -> if (error == null) item(key = "empty") { EmptyState(routes) }
                filtered.isEmpty() -> item(key = "noMatches") { HLLazyBlock { NoMatchesState() } }
            }
            for (group in groups) {
                hlSection(
                    group.sections.flatMap { listRows(it) }, key = { it.id }, headerKey = group.id,
                    header = { HLSectionHeader(MeasurementBucketing.title(of = group.header)) },
                ) { row -> ListRowContent(row, units) }
            }
            if (canLoadMore || isLoadingMore) {
                item(key = "loadMore") {
                    HLLazyBlock { HLLoadMoreRow(hasMore = true, isLoading = isLoadingMore, Modifier.testTag("measurements.list.loadMore")) { Task { loadMore() } } }
                }
            }
            item(key = "sync") { HLLazyBlock(Modifier.padding(top = HLSpace.sm)) { HLSyncStatusFooter(screenLoading = isLoading) } }
        }
    }
}

private fun LazyListScope.filterSections(model: MeasurementListModel, sources: List<MeasurementSource>, units: UnitPreferences) {
    item(key = "search") { HLLazyBlock { HLSearchField(localizedString("Search measurement"), model.searchText, { model.searchText = it }, Modifier.testTag("measurements.list.search")) } }
    item(key = "sources") { HLLazyBlock(Modifier.padding(vertical = HLSpace.sm)) { SourceFilterChips(sources, model.selectedSource) { model.selectedSource = it } } }
    hlSection(FilterRowKind.entries, key = { it }) {
        when (it) {
            FilterRowKind.values -> ValueRangeFilterControl(
                model.showValueRange, { model.showValueRange = !model.showValueRange }, model.valueMinText, { text -> model.valueMinText = text },
                model.valueMaxText, { text -> model.valueMaxText = text }, units.unitLabel(model.kind),
            )
            FilterRowKind.days -> DateRangeFilterControl(
                model.showDateRange, { model.showDateRange = !model.showDateRange }, model.dateFrom, { day -> model.dateFrom = day }, model.dateTo, { day -> model.dateTo = day },
            )
        }
    }
}

private enum class FilterRowKind { values, days }

/** One element of the lazy list. */
private sealed interface ListRow {
    val id: String

    /** [title] is null under a row that sums up: there the full date stands. */
    data class Reading(val measurement: Measurement, val title: String?) : ListRow {
        override val id: String get() = measurement.id
    }

    data class Summary(val section: MeasurementSection, val period: String) : ListRow {
        override val id: String get() = section.id
    }
}

/** The readings of a day, or a row that sums up with its readings under it while it is open. */
private fun MeasurementListModel.listRows(section: MeasurementSection): List<ListRow> = when (section) {
    is MeasurementSection.Day -> section.items.map { ListRow.Reading(it, MeasurementBucketing.rowTitle(it.recordedAt)) }
    is MeasurementSection.WeeklySummary, is MeasurementSection.MonthlySummary ->
        listOf(ListRow.Summary(section, MeasurementBucketing.summaryTitle(of = section).orEmpty())) +
            if (section.id in expandedSummaryIDs) section.items.map { ListRow.Reading(it, null) } else emptyList()
}

@Composable
private fun MeasurementListModel.ListRowContent(row: ListRow, units: UnitPreferences) = when (row) {
    is ListRow.Summary -> MeasurementSummaryRow(row.period, kind, row.section.items, units, isExpanded = row.id in expandedSummaryIDs) { toggle(row.id) }
    is ListRow.Reading -> when {
        isSelecting -> SelectableRow(row, units)
        // Under a summary the readings are looked at; they are changed where they stand one by one.
        row.title == null -> MeasurementExplainedRow(row.measurement, units)
        else -> MeasurementSwipeRow(row.measurement, units, row.title, onEdit = { editing = it }, onDelete = { performDelete(it) })
    }
}

/** The edit mode of the system's list: a circle before the row, and the whole row checks it. One of the server's own cannot be chosen. */
@Composable
private fun MeasurementListModel.SelectableRow(row: ListRow.Reading, units: UnitPreferences) {
    val measurement = row.measurement
    if (measurement.isServerDerivedReadOnly) return MeasurementRow(measurement, units, title = row.title)
    val isChosen = measurement.id in selection
    HLRowButton({ selection = if (isChosen) selection - measurement.id else selection + measurement.id }, Modifier.semantics { selected = isChosen }) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.rowGap), Alignment.CenterVertically) {
            Image(if (isChosen) "checkmark.circle.fill" else "circle", font = Font.hlIcon(HLIconSize.rowAction), foregroundStyle = if (isChosen) HLText.primary else HLText.tertiary)
            MeasurementRow(measurement, units, title = row.title)
        }
    }
}

@Composable
private fun MeasurementListModel.BulkDeleteBar() = Row(Modifier.fillMaxWidth(), Arrangement.End) {
    HLDeleteButton(
        HLDeleteButton.Form.bar,
        HLDeleteAction.confirmed(localizedString("Delete %lld measurements?", selection.size), localizedString("measurements.bulkDelete.confirm.message")) { performBulkDelete() },
        Modifier.testTag("measurements.list.bulkDelete"),
        title = localizedString("Delete %lld entries", selection.size),
        enabled = selection.isNotEmpty(),
    )
}

/** The button names the next step. For the blood pressure a line says that the app of the cuff can bring the readings too. */
@Composable
private fun MeasurementListModel.EmptyState(routes: MeasurementListRoutes) {
    val openHealthAccess = routes.openHealthAccess.takeIf { kind == MetricKind.bloodPressure }
    HLEmptyState(
        "tray", localizedString("No measurements yet"), Modifier.testTag("measurements.list.empty"),
        message = if (openHealthAccess != null) localizedString("measurements.empty.bp.vendorHint") else null,
    ) {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterHorizontally) {
            HLButton(
                localizedString("Log a measurement"), Modifier.testTag("measurements.list.empty.log"), systemImage = "plus", variant = HLButton.Variant.secondary,
                action = routes.logMeasurement,
            )
            if (openHealthAccess != null) HLTextLink(localizedString("devices.vendorApp.healthLink"), Modifier.testTag("measurements.list.empty.vendorApp"), action = openHealthAccess)
        }
    }
}

// omitted: paneSelection, trend, detailPane, paneReading, paneRow, HLListDetail, HLPaneSelection, MeasurementListTrend, MeasurementListPane, MeasurementListTrendCover: the reading and its trend beside the list, on an iPad and an open Duo
// omitted: toolbar, tabBar: the bar with the deletion stands above the one of the tabs, so that one need not go
// inlined: recomputeFiltered, scheduleSearchDebounce, searchDebounceTask, debouncedSearchText, filteredCache, bucketedGroups, availableSourcesCache: remembered in Content by what they are made from
// inlined: bulkDeleteAction, bulkDeleteButton: BulkDeleteBar
// inlined: updateRows: rows is one value, changed as a whole
// inlined: vendorMonitorHint, sectionRows, loadMoreSection, emptyState, list: functions above
// inlined: editMode, isSelecting: isSelecting and select
// inlined: hlFormRowSurface, HLSpace.xs 0 of 2: hlSection
// inlined: hlRefresh: HlPullToRefresh around the page
