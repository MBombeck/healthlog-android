package dev.healthlog.android.screens.mood

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLLoadMoreRow
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSwipeAction
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.monthYear
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.MeasurementListResponse
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.ServerMoodLevel
import dev.healthlog.android.models.serverCases
import dev.healthlog.android.repositories.MoodEntrySource
import dev.healthlog.android.repositories.MoodHistoryFilter
import dev.healthlog.android.repositories.MoodHistoryPeriod
import dev.healthlog.android.stores.MoodStore
import dev.healthlog.android.stores.MoodTagCatalogStore
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.Task
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException

internal object MoodHistoryScreen {
    data class MonthBucket(val month: Instant, val title: String, val entries: List<MoodEntry>)

    /** Not what is dated ahead: a clock or an import that is a day off. */
    fun visible(entries: List<MoodEntry>, now: Instant = HLClock.now()): List<MoodEntry> = entries.filter { it.recordedAt <= now }

    /** One section for each month, the newest first. */
    fun buckets(entries: List<MoodEntry>, calendar: Calendar = Calendar.current): List<MonthBucket> =
        visible(entries).sortedByDescending { it.recordedAt }
            .groupBy { calendar.day(it.recordedAt).withDayOfMonth(1) }
            .map { (month, entries) ->
                val first = calendar.date(month.year, month.monthValue, 1)
                MonthBucket(first, HLDateFormat.monthYear(first), entries)
            }

    fun periodLabel(period: MoodHistoryPeriod): String = when (period) {
        MoodHistoryPeriod.all -> "All time"
        MoodHistoryPeriod.last7Days -> "Last 7 days"
        MoodHistoryPeriod.last30Days -> "Last 30 days"
        MoodHistoryPeriod.last90Days -> "Last 90 days"
        MoodHistoryPeriod.lastYear -> "Last year"
        MoodHistoryPeriod.custom -> "Custom"
    }

    fun sourceLabel(source: MoodEntrySource): String = when (source) {
        MoodEntrySource.manual -> "Manual"
        MoodEntrySource.moodlog -> "moodLog"
        MoodEntrySource.web -> "Web"
        MoodEntrySource.telegram -> "Telegram"
        MoodEntrySource.daylio -> "Daylio"
        MoodEntrySource.notification -> "mood.source.notification"
    }

    internal const val pageSize = 25
}

/** The `@State` of the page: the filter, and the pages of the list that are here. */
internal class MoodHistoryModel(private val store: MoodStore) {
    var draftFilter by mutableStateOf(MoodHistoryFilter())
    private var appliedFilter = MoodHistoryFilter()
    var historyEntries: List<MoodEntry> by mutableStateOf(emptyList())
        private set
    var meta: MeasurementListResponse.ListMeta? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var loadError: HLError? by mutableStateOf(null)
        private set
    private var hasLoaded = false
    private var activeRequest: Any? = null

    val hasMore: Boolean get() = meta?.total?.let { historyEntries.size < it } ?: false

    /** The first page, once: a page that is uncovered again keeps what it has. */
    suspend fun loadFirst() {
        if (!hasLoaded) load(reset = true)
    }

    suspend fun apply(filter: MoodHistoryFilter) {
        draftFilter = filter
        appliedFilter = filter
        load(reset = true)
    }

    suspend fun load(reset: Boolean) {
        if (isLoading && !reset) return
        val request = Any()
        activeRequest = request
        isLoading = true
        try {
            if (reset) {
                loadError = null
                historyEntries = emptyList()
                meta = null
            }
            val response = store.history(appliedFilter.query(limit = MoodHistoryScreen.pageSize, offset = if (reset) 0 else historyEntries.size))
            if (activeRequest !== request) return
            val known = historyEntries.mapTo(mutableSetOf()) { it.id }
            historyEntries = if (reset) response.entries else historyEntries + response.entries.filter { it.id !in known }
            meta = response.meta
            loadError = null
            hasLoaded = true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: HLError) {
            if (activeRequest === request) loadError = error
        } catch (error: Exception) {
            if (activeRequest === request) loadError = HLError.Unknown(error.localizedMessage.orEmpty())
        } finally {
            if (activeRequest === request) isLoading = false
        }
    }
}

/** Every entry, month by month, narrowed by period, mood and source. The next page comes when the end is reached. */
@Composable
fun MoodHistoryScreen(store: MoodStore, catalog: MoodTagCatalogStore, onBack: () -> Unit) {
    val model = rememberPageStore("mood.history") { MoodHistoryModel(store) }
    var editing by remember { mutableStateOf<MoodEntry?>(null) }
    LaunchedEffect(Unit) { model.loadFirst() }
    HLNavigationPage(onBack, title = localizedString("History")) {
        HLForm {
            FilterSection(model)
            val error = model.loadError
            when {
                model.historyEntries.isEmpty() && error != null -> Section { HLErrorState(retry = { model.load(reset = true) }, message = error.userFacingDescription) }
                model.historyEntries.isEmpty() && model.isLoading -> Section { HLAsyncListSkeletonRows(rowCount = 4) }
                model.historyEntries.isEmpty() -> Section {
                    HLEmptyState("face.smiling", localizedString("No entries"), Modifier.fillMaxWidth().padding(vertical = HLLayout.sectionGapBefore))
                }
                else -> {
                    for (bucket in MoodHistoryScreen.buckets(model.historyEntries)) {
                        key(bucket.month) { MonthSection(bucket, catalog, onEdit = { editing = it }) { if (store.delete(it)) model.load(reset = true) } }
                    }
                    if (model.hasMore) {
                        Section {
                            HLLoadMoreRow(hasMore = true, isLoading = model.isLoading, trigger = HLLoadMoreRow.Trigger.onAppear, rows = model.historyEntries.size) {
                                Task { model.load(reset = false) }
                            }
                        }
                    }
                }
            }
        }
    }
    Sheet(editing, onDismiss = { editing = null }) { entry ->
        EditMoodSheet(entry, store, catalog) {
            editing = null
            Task { model.load(reset = true) }
        }
    }
}

@Composable
private fun MonthSection(bucket: MoodHistoryScreen.MonthBucket, catalog: MoodTagCatalogStore, onEdit: (MoodEntry) -> Unit, delete: suspend (MoodEntry) -> Unit) {
    val edit = HLControlWord.edit.text
    Section(header = { HLSectionHeader(bucket.title) }) {
        for (entry in bucket.entries) {
            key(entry.id) {
                // The store offers the way back, so nothing is asked.
                HlSwipeDelete(HLDeleteAction.undoable { delete(entry) }, also = listOf(HLSwipeAction(edit, "pencil") { onEdit(entry) })) { row ->
                    MoodEntryRow(entry, catalog.catalog, row)
                }
            }
        }
    }
}

@Composable
private fun FilterSection(model: MoodHistoryModel) = Section(header = { HLSectionHeader(localizedString("Filters")) }) {
    val filter = model.draftFilter
    HLFormPicker(
        localizedString("Period"),
        filter.period,
        { period ->
            // The last days of the account, not of the phone.
            val range = MoodHistoryFilter.defaultCustomRange()
            model.draftFilter = if (period != MoodHistoryPeriod.custom) {
                filter.copy(period = period)
            } else {
                filter.copy(period = period, customFrom = filter.customFrom ?: range.from, customTo = filter.customTo ?: range.to)
            }
        },
        MoodHistoryPeriod.entries,
    ) { localizedString(MoodHistoryScreen.periodLabel(it)) }
    if (filter.period == MoodHistoryPeriod.custom) {
        DayPicker(localizedString("From"), filter.customFrom ?: MoodHistoryFilter.defaultCustomRange().from) { model.draftFilter = filter.copy(customFrom = it) }
        DayPicker(localizedString("To"), filter.customTo ?: MoodHistoryFilter.defaultCustomRange().to) { model.draftFilter = filter.copy(customTo = it) }
    }
    HLFormPicker(localizedString("Mood"), filter.mood, { model.draftFilter = filter.copy(mood = it) }, listOf(null) + ServerMoodLevel.serverCases) {
        if (it == null) localizedString("All moods") else MoodCopy.levelLabel(it.score)
    }
    HLFormPicker(localizedString("Source"), filter.source, { model.draftFilter = filter.copy(source = it) }, listOf(null) + MoodEntrySource.entries) {
        localizedString(if (it == null) "All sources" else MoodHistoryScreen.sourceLabel(it))
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
        if (filter != MoodHistoryFilter()) {
            HLLinkButton(localizedString("Reset"), Modifier.width(IntrinsicSize.Max), alignment = HLLinkButton.Alignment.leading) { Task { model.apply(MoodHistoryFilter()) } }
        }
        Spacer(Modifier.weight(1f))
        model.meta?.total?.let { Text(localizedString("%lld entries", it), HLTextRole.rowSubtitle) }
        HLLinkButton(localizedString("Apply"), Modifier.width(IntrinsicSize.Max), alignment = HLLinkButton.Alignment.leading) { Task { model.apply(model.draftFilter) } }
    }
}

/** Days are chosen in the zone of the account. */
@Composable
private fun DayPicker(title: String, key: String, onChange: (String) -> Unit) = DatePicker(
    ProfileDay.startOfDay(forKey = key, timeZone = ProfileDay.timeZone) ?: HLClock.now(),
    { onChange(ProfileDay.key(it, timeZone = ProfileDay.timeZone)) },
    displayedComponents = setOf(DatePickerComponent.date),
    zone = ProfileDay.timeZone,
) { HLRowTitle(title) }

// inlined: moodBinding, periodBinding, customFromBinding, customToBinding, pickerDate, emptyState, reloadID, activeRequestID: in the model and in the rows
