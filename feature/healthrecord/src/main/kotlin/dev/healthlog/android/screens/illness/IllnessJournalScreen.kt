package dev.healthlog.android.screens.illness

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.healthlog.android.designsystem.FeatureDisabledCard
import dev.healthlog.android.designsystem.HLAsyncListPhase
import dev.healthlog.android.designsystem.HLAsyncListScreen
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSwipeAction
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.screens.HealthRecordRoutes
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.IllnessStore
import dev.healthlog.android.stores.ModuleOptInPresentation
import dev.healthlog.android.stores.canManageSymptoms
import dev.healthlog.android.stores.optInPresentation
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

/**
 * The journal of illnesses: what runs, what is over, the children under their
 * parent. Switched off it shows the switch, or the server's reason when somebody
 * else switched it off.
 */
@Composable
fun IllnessJournalScreen(container: AppContainer, routes: HealthRecordRoutes, onBack: () -> Unit) {
    val store = container.illnessStore
    val gate = container.moduleGate
    val path = LocalNavigationPath.current
    var showAddSheet by rememberSaveable { mutableStateOf(false) }
    var editingEpisode by remember { mutableStateOf<IllnessEpisodeDTO?>(null) }
    var includeResolved by rememberSaveable { mutableStateOf(true) }
    var didAppear by rememberSaveable { mutableStateOf(false) }
    var isEnabled by remember { mutableStateOf(gate.isEnabled(ModuleKey.illness)) }
    // Every episode, always: a parent can be over while its child runs. The switch only decides what is shown.
    val reload: suspend () -> Unit = { store.load(includeResolved = true) }

    LaunchedEffect(Unit) {
        isEnabled = gate.isEnabled(ModuleKey.illness)
        didAppear = true
        if (isEnabled) reload()
    }

    val isOff = !isEnabled || store.isDisabled
    val offReason = if (isOff) (gate.optInPresentation(ModuleKey.illness) as? ModuleOptInPresentation.Explain)?.reason else null
    when {
        offReason != null -> HLNavigationPage(onBack, title = localizedString("illness.journal.navTitle")) {
            HLPage { FeatureDisabledCard(variant = FeatureDisabledCard.Variant.hero, reason = offReason) }
        }
        isOff -> IllnessOptInScreen(gate, onBack, onEnabled = {
            isEnabled = true
            Task { reload() }
        })
        else -> HLNavigationPage(
            onBack,
            // The short name keeps the title in the middle beside the two actions.
            title = localizedString("illness.journal.navTitle"),
            actions = actions(
                showInsights = { path?.add(PushedPage { IllnessInsightsScreen(store, onBack = { path.pop() }) }) },
                showSymptoms = { path?.add(PushedPage { SymptomManagementScreen(container, onBack = { path.pop() }) }); Unit }.takeIf { container.canManageSymptoms },
            ) { showAddSheet = true },
        ) {
            HLAsyncListScreen(
                phase = phase(store, didAppear, reload),
                refresh = reload,
                loading = { HLAsyncListSkeletonRows() },
                empty = {
                    HLEmptyState("heart.text.square", localizedString("illness.empty.title"), message = localizedString("illness.empty.message")) {
                        HLButton(localizedString("illness.add.title"), Modifier.testTag("illness.empty.add"), systemImage = "plus", variant = HLButton.Variant.secondary) {
                            showAddSheet = true
                        }
                    }
                },
            ) {
                LoadedRows(store, includeResolved, { includeResolved = it }) { episode, childCount, modifier ->
                    EpisodeRow(
                        episode, childCount, store, modifier,
                        open = { path?.add(PushedPage { IllnessEpisodeDetailScreen(container, store, episode, routes, onBack = { path.pop() }) }) },
                        edit = { editingEpisode = episode },
                    )
                }
            }
        }
    }

    Sheet(showAddSheet, { showAddSheet = false }) { AddEpisodeSheet(store) }
    Sheet(editingEpisode, { editingEpisode = null }) { EditEpisodeSheet(store, it) }
}

/** One group: the look back waits in "More", adding stands at the edge. */
@Composable
private fun actions(showInsights: () -> Unit, showSymptoms: (() -> Unit)?, add: () -> Unit): HLTabHeaderActions {
    val insights = localizedString("illness.insights.title")
    val symptoms = localizedString("symptoms.manage.entry")
    return HLTabHeaderActions(
        HLTabHeaderAction.more(identifier = "illness.toolbar.more") {
            Button(insights, systemImage = "chart.bar.xaxis", identifier = "illness.toolbar.insights", action = showInsights)
            if (showSymptoms != null) Button(symptoms, systemImage = "slider.horizontal.3", identifier = "illness.toolbar.symptoms", action = showSymptoms)
        },
        HLTabHeaderAction.add(localizedString("illness.add.title"), "illness.toolbar.add", add),
    )
}

/** A failure without anything to show is a failure, not an empty journal. */
private fun phase(store: IllnessStore, didAppear: Boolean, reload: suspend () -> Unit): HLAsyncListPhase = when {
    store.episodes.isNotEmpty() -> HLLoadPhase.Loaded
    !didAppear || store.isLoading -> HLLoadPhase.Loading
    store.lastError != null -> HLLoadPhase.Error(reload)
    else -> HLLoadPhase.Empty
}

@Composable
private fun LoadedRows(
    store: IllnessStore,
    includeResolved: Boolean,
    onIncludeResolved: (Boolean) -> Unit,
    row: @Composable (IllnessEpisodeDTO, childCount: Int, Modifier) -> Unit,
) {
    val (activeGroups, resolvedGroups) = IllnessPresentation.groupEpisodes(store.episodes).partition { it.parent.isActive }
    Section {
        Toggle(includeResolved, onIncludeResolved, Modifier.testTag("illness.journal.showResolvedToggle")) {
            HLRowTitle(localizedString("illness.journal.showResolved"))
        }
    }
    if (activeGroups.isNotEmpty()) {
        Section(header = { HLSectionHeader(localizedString("illness.journal.section.active")) }) { for (group in activeGroups) EpisodeGroup(group, row) }
    }
    if (includeResolved && resolvedGroups.isNotEmpty()) {
        Section(header = { HLSectionHeader(localizedString("illness.journal.section.resolved")) }) { for (group in resolvedGroups) EpisodeGroup(group, row) }
    }
    Section(footer = { HLSyncStatusFooter(screenLoading = store.isLoading) }) {}
}

/** A child steps in by one inset, so it reads as a part of the one above it. */
@Composable
private fun EpisodeGroup(group: IllnessEpisodeGroup, row: @Composable (IllnessEpisodeDTO, childCount: Int, Modifier) -> Unit) {
    key(group.id) { row(group.parent, group.children.size, Modifier) }
    for (child in group.children) key(child.id) { row(child, 0, Modifier.padding(start = HLLayout.cardInset)) }
}

@Composable
private fun EpisodeRow(episode: IllnessEpisodeDTO, childCount: Int, store: IllnessStore, modifier: Modifier, open: () -> Unit, edit: () -> Unit) = HlSwipeDelete(
    HLDeleteAction.confirmed(title = localizedString("illness.delete.confirm.title")) { store.deleteEpisode(episode, undoMessage = localized("illness.delete.undo")) },
    also = listOf(HLSwipeAction(localizedString("illness.edit.action"), "pencil", action = edit)),
) { row -> HlRowLink(open, modifier.then(row)) { IllnessEpisodeRow(episode, childCount) } }

/** The name, one line of side facts, the course as the status. */
@Composable
fun IllnessEpisodeRow(episode: IllnessEpisodeDTO, childCount: Int = 0, modifier: Modifier = Modifier) {
    val content = IllnessEpisodeRowContent(episode, childCount)
    HLRow(
        content.title,
        modifier.clearAndSetSemantics { contentDescription = content.spoken },
        detail = content.detail,
        status = HLRowStatus(content.status),
        leading = { HLRowGlyph(content.symbol) },
    )
}
// omitted: HLListDetail, HLPaneSelection, selection, showsDetailBeside, shownEpisodes, episodeIDs, paneEpisode, detailPane, hlPaneRow, listMenu, isDetailColumn: the episode beside the list on an iPad
// inlined: IllnessEpisodeRoute, listRoot, menuItems: the page is pushed as a PushedPage; list and menu are in the screen
// omitted: SectionRootHeader, headsItself, illness_journal_title: the heading of a page that is a tab of a side bar; there is none here
// inlined: hlSectionRootTitle: the title of the page
// inlined: hlFreeAreaListRow: HLAsyncListScreen places the empty state
// inlined: ErrorState: HLAsyncListScreen draws the failed state
// omitted: HLRowButton, hlHoldsPane: choose the episode beside its list
