package dev.healthlog.android.screens.visits

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLAsyncListErrorRow
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLazyBlock
import dev.healthlog.android.designsystem.HLLazyPage
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowEdit
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.HlRowActions
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.hlSection
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.Visit
import dev.healthlog.android.models.VisitPermissions
import dev.healthlog.android.models.VisitServerSupport
import dev.healthlog.android.repositories.VisitsRepository
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.VisitsStore
import dev.healthlog.android.stores.load

/** What the signed-in person may do with the visits of the record that is open. */
val AppContainer.visitPermissions: VisitPermissions
    get() = VisitPermissions.of((authStore.phase as? AuthStore.Phase.Authenticated)?.user?.accountAccess?.active)

private val VisitsStore.phase: HLLoadPhase
    get() = when {
        !isEmpty -> HLLoadPhase.Loaded
        isLoading || !hasLoaded && lastError == null -> HLLoadPhase.Loading
        lastError != null && !hasLoaded -> HLLoadPhase.Error { load() }
        else -> HLLoadPhase.Empty
    }

/** The booked visits, the next one first, then the past ones, the last one first. Under them the address book and the procedures. */
@Composable
fun VisitsScreen(container: AppContainer, onBack: () -> Unit, open: (Any) -> Unit) {
    val store = container.visitsStore
    val permissions = container.visitPermissions
    var sheet: VisitSheetTarget? by remember { mutableStateOf(null) }
    LaunchedEffect(store) { store.load() }
    val add = HLTabHeaderAction.add(localizedString("visit.form.createTitle"), "visits.toolbar.add") { sheet = VisitSheetTarget.New() }
    val actions = if (permissions.canAdd && store.phase == HLLoadPhase.Loaded) HLTabHeaderActions(add) else HLTabHeaderActions.none
    HLNavigationPage(onBack, Modifier.testTag("visits.screen"), title = localizedString("visits.title"), actions = actions) {
        HlPullToRefresh(action = { store.load(forceRevalidate = true) }) {
            HLLazyPage {
                when (val phase = store.phase) {
                    HLLoadPhase.Loading -> item(key = "loading") { HLLazyBlock { HLAsyncListSkeletonRows() } }
                    is HLLoadPhase.Error -> item(key = "error") { HLLazyBlock { HLAsyncListErrorRow(phase.retry) } }
                    HLLoadPhase.Empty -> item(key = "empty") { HLLazyBlock { EmptyRows(store.isRouteMissing, permissions.canAdd) { sheet = VisitSheetTarget.New() } } }
                    HLLoadPhase.Loaded -> visitRows(store, permissions, edit = { sheet = VisitSheetTarget.Edit(it) }, open)
                }
            }
        }
    }
    Sheet(sheet, { sheet = null }) { VisitSheet(container, it) }
}

object VisitsScreen {
    /** Once there is a procedure to show, or the list is full and an older one may lie beyond it. */
    fun showsProcedures(past: List<Visit>, knowsProcedures: Boolean = VisitServerSupport.procedures()): Boolean =
        knowsProcedures && (past.size >= VisitsRepository.armLimit || past.any { it.kind == "PROCEDURE" && it.status == "DONE" })
}

/** Nothing recorded yet, or a server without visits: a calm note, never an error. */
@Composable
private fun EmptyRows(isRouteMissing: Boolean, canAdd: Boolean, add: () -> Unit) = HlStateFreeArea {
    if (isRouteMissing) {
        HLEmptyState(VisitsPresentation.symbol, localizedString("visits.title"), Modifier.testTag("visits.empty"), message = localizedString("visits.unavailable"))
    } else {
        HLEmptyState(VisitsPresentation.symbol, localizedString("visits.empty"), Modifier.testTag("visits.empty")) {
            if (canAdd) HLButton(localizedString("visit.form.createTitle"), Modifier.testTag("visits.empty.add"), systemImage = "plus", variant = HLButton.Variant.secondary, action = add)
        }
    }
}

private fun LazyListScope.visitRows(store: VisitsStore, permissions: VisitPermissions, edit: (String) -> Unit, open: (Any) -> Unit) {
    store.lastError?.let { item(key = "failure") { HLLazyBlock { HLFormErrorText(it) } } }
    fun arm(visits: List<Visit>, title: String) {
        if (visits.isEmpty()) return
        hlSection(visits, key = { it.id }, headerKey = title, header = { HLSectionHeader(localizedString(title), rank = HLSectionRank.group) }) { VisitListRow(it, permissions, store, edit, open) }
    }
    arm(store.upcoming, "visits.upcoming")
    arm(store.past, "visits.past")
    item(key = "more") {
        HLLazyBlock(Modifier.padding(top = HLLayout.cardGap)) {
            Section {
                HLSettingsActionRow(localizedString("practitioners.title"), HLSettingsActionRow.Presents.push, Modifier.testTag("visits.practitioners")) { open(PractitionersRoute) }
                if (VisitsScreen.showsProcedures(store.past)) {
                    HLSettingsActionRow(localizedString("visits.procedures.title"), HLSettingsActionRow.Presents.push, Modifier.testTag("visits.openProcedures")) { open(ProceduresRoute) }
                }
            }
        }
    }
    item(key = "sync") { HLLazyBlock(Modifier.padding(top = HLSpace.sm)) { HLSyncStatusFooter(screenLoading = store.isLoading) } }
}

/** Edit and delete only for who may manage the record. A deleted visit can be brought back. */
@Composable
private fun VisitListRow(visit: Visit, permissions: VisitPermissions, store: VisitsStore, edit: (String) -> Unit, open: (Any) -> Unit) {
    val link = @Composable { row: Modifier -> HlRowLink({ open(VisitRoute(visit.id)) }, row.testTag("visits.list.row")) { VisitRow(visit) } }
    if (!permissions.canManage) return link(Modifier)
    HlRowActions(HLDeleteAction.undoable { store.delete(visit) }, HLRowEdit(localizedString("visit.form.editTitle")) { edit(visit.id) }) { link(it) }
}

/** One visit on a stack. */
data class VisitRoute(val id: String)

@Composable
fun VisitRow(visit: Visit) = HLRow(
    VisitsPresentation.title(visit), detail = VisitsPresentation.detail(visit), leading = { HLRowGlyph(VisitsPresentation.symbol) },
)

fun isVisitsRoute(route: Any): Boolean = route == MoreRoute.visits || route is VisitRoute || route == PractitionersRoute || route == ProceduresRoute

/** The pages of the visits, on whichever stack they were opened. */
@Composable
fun VisitsDestinations(route: Any, container: AppContainer, path: SnapshotStateList<Any>, openRelated: (RelatedLink) -> (() -> Unit)?) {
    val open: (Any) -> Unit = { path += it }
    val onBack: () -> Unit = { path.pop() }
    when (route) {
        MoreRoute.visits -> VisitsScreen(container, onBack, open)
        is VisitRoute -> VisitDetailScreen(container, route.id, openRelated, onBack)
        PractitionersRoute -> PractitionersScreen(container, onBack)
        ProceduresRoute -> ProceduresScreen(container.visitsStore, onBack, open)
        else -> error("no page for $route")
    }
}

// omitted: HLListDetail, selection, showsDetailBeside, detailPane, hlHoldsPane, hlPaneRow: the page beside the list of an iPad
// inlined: listRoot, pageActions, VisitRowSwipe, emptyRows, row: the page and VisitListRow
// omitted: SectionRootHeader, hlSectionRootTitle: the heading of a page that is a tab of a side bar
// inlined: HLAsyncListScreen, HLRowButton, hlDeleteConfirmation: the phases above and VisitListRow
