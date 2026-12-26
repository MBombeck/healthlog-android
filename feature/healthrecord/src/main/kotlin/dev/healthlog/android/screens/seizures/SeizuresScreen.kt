package dev.healthlog.android.screens.seizures

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAsyncListPhase
import dev.healthlog.android.designsystem.HLAsyncListScreen
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLoadMoreRow
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSwipeAction
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.models.seizures.SeizureClusterRule
import dev.healthlog.android.models.seizures.SeizureDateFormat
import dev.healthlog.android.models.seizures.SeizureDiaryDTO
import dev.healthlog.android.models.seizures.SeizureDiarySummaryDTO
import dev.healthlog.android.models.seizures.SeizureEventDTO
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.SeizuresStore
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.Task
import java.time.Instant

/** The page of one seizure on the stack, for the tap on a notice about a cluster. */
data class SeizureEventRoute(val id: String, val day: Instant? = null)

/** What the page puts up. */
sealed interface SeizureSheet {
    data object New : SeizureSheet
    data class Edit(val event: SeizureEventDTO) : SeizureSheet
    data object Rule : SeizureSheet
}

/** The diary of seizures: the timer first, then what the server says about the period, then every seizure. */
@Composable
fun SeizuresScreen(store: SeizuresStore, medications: MedicationsStore, onBack: () -> Unit) {
    val path = LocalNavigationPath.current
    var sheet by remember { mutableStateOf<SeizureSheet?>(null) }
    val showTypes: () -> Unit = { path?.add(PushedPage { SeizureTypesScreen(store, medications, onBack = { path.pop() }) }) }
    LaunchedEffect(Unit) { store.load() }
    HLNavigationPage(
        onBack,
        Modifier.testTag("seizures.screen"),
        title = localizedString("seizures.title"),
        actions = if (store.isDisabled) HLTabHeaderActions.none else pageActions(showTypes, rule = { sheet = SeizureSheet.Rule }, add = { sheet = SeizureSheet.New }),
    ) {
        if (store.isDisabled) {
            HLPage { HLEmptyState(SeizureSymbols.module, localizedString("seizures.title"), message = localizedString("seizures.module.offDescription")) }
        } else {
            HLAsyncListScreen(phase = phase(store), refresh = { store.load() }, empty = {}) {
                LoadedRows(
                    store,
                    onSheet = { sheet = it },
                    showTypes = showTypes,
                    open = { event -> path?.add(PushedPage { SeizureEventDetailScreen(store, event.id, onBack = { path.pop() }) }) },
                )
            }
        }
    }
    Sheet(sheet, { sheet = null }) {
        when (it) {
            SeizureSheet.New -> SeizureEventSheet(store, editing = null)
            is SeizureSheet.Edit -> SeizureEventSheet(store, editing = it.event)
            SeizureSheet.Rule -> SeizureRuleSheet(store)
        }
    }
}

@Composable
private fun pageActions(types: () -> Unit, rule: () -> Unit, add: () -> Unit): HLTabHeaderActions {
    val typesTitle = localizedString("seizures.types.manage")
    val ruleTitle = localizedString("seizures.rule.title")
    return HLTabHeaderActions(
        HLTabHeaderAction.more(identifier = "seizures.toolbar.more") {
            Button(typesTitle, systemImage = "list.bullet", identifier = "seizures.toolbar.types", action = types)
            Button(ruleTitle, systemImage = "clock.arrow.2.circlepath", identifier = "seizures.toolbar.rule", action = rule)
        },
        HLTabHeaderAction.add(localizedString("seizures.sheet.newTitle"), "seizures.toolbar.add", add),
    )
}

private fun phase(store: SeizuresStore): HLAsyncListPhase = when {
    store.diary != null -> HLLoadPhase.Loaded
    store.lastError != null && !store.isLoading -> HLLoadPhase.Error { store.load() }
    else -> HLLoadPhase.Loading
}

@Composable
private fun LoadedRows(store: SeizuresStore, onSheet: (SeizureSheet) -> Unit, showTypes: () -> Unit, open: (SeizureEventDTO) -> Unit) {
    Section(
        header = { HLSectionHeader(localizedString("seizures.quick.title")) },
        footer = { Text(localizedString("seizures.safety.header")) },
    ) {
        SeizureQuickLogCard(
            store,
            onAddDetails = {
                store.dismissRecorded()
                onSheet(SeizureSheet.Edit(it))
            },
            onLogPast = { onSheet(SeizureSheet.New) },
            onManageTypes = showTypes,
        )
    }
    store.diary?.let { diary -> diary.summary?.let { SeizureSummarySection(it, diary.settings.rule) } }
    EventsSection(store, open, edit = { onSheet(SeizureSheet.Edit(it)) })
    // Older ones on a tap, 90 days at a time, never by scrolling.
    if (store.canLoadOlder) HLLoadMoreRow(hasMore = true, isLoading = store.isLoadingOlder, Modifier.testTag("seizures.list.loadOlder")) { Task { store.loadOlder() } }
    Section(footer = { HLSyncStatusFooter(screenLoading = store.isLoading) }) {}
}

@Composable
private fun EventsSection(store: SeizuresStore, open: (SeizureEventDTO) -> Unit, edit: (SeizureEventDTO) -> Unit) {
    val diary = store.diary
    val events = store.events
    val clustered = diary?.summary?.clusteredEventIDs.orEmpty()
    Section(
        header = { HLSectionHeader(localizedString("seizures.list.title")) },
        footer = if (diary?.truncated == true || store.olderTruncated) { { Text(localizedString("seizures.list.truncated")) } } else null,
    ) {
        if (events.isEmpty()) Text(localizedString("seizures.list.empty"), HLTextRole.note, Modifier.testTag("seizures.list.empty"))
        for (event in events) {
            key(event.id) {
                HlSwipeDelete(
                    HLDeleteAction.confirmed(title = localizedString("seizures.sheet.deleteTitle"), message = localizedString("seizures.sheet.deleteBody")) { store.delete(event) },
                    also = listOf(HLSwipeAction(localizedString("seizures.detail.edit"), "pencil") { edit(event) }),
                ) { row -> HlRowLink({ open(event) }, row.testTag("seizures.list.row")) { SeizureEventRow(event, diary, clustered = event.id in clustered) } }
            }
        }
    }
}

/** The type, when and how long, and one quiet word. The link around it reads them as one. */
@Composable
fun SeizureEventRow(event: SeizureEventDTO, diary: SeizureDiaryDTO?, clustered: Boolean = false) = HLRow(
    SeizurePresentation.typeName(of = event, `in` = diary),
    detail = SeizurePresentation.detail(event),
    status = SeizurePresentation.status(event, clustered = clustered)?.let { HLRowStatus(it) },
    leading = { HLRowGlyph(SeizureSymbols.module) },
)

/** What the server says about the period, as it says it. */
@Composable
fun SeizureSummarySection(summary: SeizureDiarySummaryDTO, rule: SeizureClusterRule) = Section(
    Modifier.testTag("seizures.summary"),
    header = { HLSectionHeader(localizedString("seizures.summary.title")) },
    footer = {
        if (summary.suspected > 0) Text(localizedString("seizures.summary.suspected %lld", summary.suspected))
        Text(localizedString("seizures.summary.undercount"))
    },
) {
    val since = SeizureDateFormat.parse(summary.from)?.let { HLDateFormat.date(it, HLDateFormat.Style.abbreviated) } ?: summary.from
    SummaryRow(localizedString("seizures.summary.recorded %@", since), summary.seizures)
    SummaryRow(localizedString("seizures.summary.seizureDays"), summary.seizureDays)
    summary.streak.daysSinceLast?.let { SummaryRow(localizedString("seizures.summary.sinceLast"), it) }
    SummaryRow(localizedString("seizures.summary.longestFree"), summary.streak.longestFreeDays)
    SummaryRow(localizedString("seizures.summary.clusters %@", SeizurePresentation.ruleText(rule)), summary.clusters.size)
    SummaryRow(localizedString("seizures.summary.niceClusters"), summary.niceClusterCount)
}

@Composable
private fun SummaryRow(title: String, value: Int) = HLRow(title, value = HLNumberFormat.decimal(value.toDouble(), fractionDigits = 0))
// omitted: SectionRootHeader: the heading of a page that is a tab of a side bar
// inlined: hlSectionRootTitle: the title of the page
// inlined: new, edit, rule: `New`, `Edit` and `Rule`, cases of an interface
// inlined: HLAsyncListSkeletonRows: what HLAsyncListScreen shows while it loads
// inlined: HLSpace.xs 0 of 1: the foot of a Section has this gap
// omitted: HLListDetail, HLRowButton, hlHoldsPane, hlPaneRow: the event beside its list, on a window wide enough for two
// inlined: hlRowActions: HlRowActions
