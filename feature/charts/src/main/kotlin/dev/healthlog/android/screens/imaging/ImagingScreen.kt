package dev.healthlog.android.screens.imaging

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLAsyncListErrorRow
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLazyBlock
import dev.healthlog.android.designsystem.HLLazyPage
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowEdit
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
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
import dev.healthlog.android.models.imaging.ImagingExam
import dev.healthlog.android.models.imaging.ImagingModality
import dev.healthlog.android.models.imaging.ImagingPermissions
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.ImagingStore
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.imagingStore
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized

/** What the signed-in person may do in the record that is open. */
internal val AppContainer.imagingPermissions: ImagingPermissions
    get() = ImagingPermissions.of((authStore.phase as? AuthStore.Phase.Authenticated)?.user?.accountAccess?.active)

private val ImagingStore.phase: HLLoadPhase
    get() = when {
        exams.isNotEmpty() -> HLLoadPhase.Loaded
        isLoading || !hasLoaded && lastError == null -> HLLoadPhase.Loading
        lastError != null && !hasLoaded -> HLLoadPhase.Error { load() }
        else -> HLLoadPhase.Empty
    }

/** The imaging exams, newest first, one group a year. */
@Composable
fun ImagingScreen(container: AppContainer, onBack: () -> Unit, open: (Any) -> Unit) {
    val store = container.imagingStore
    val permissions = container.imagingPermissions
    var showAdd by remember { mutableStateOf(false) }
    var editing: ImagingExam? by remember { mutableStateOf(null) }
    var chosen: ImagingModality? by remember { mutableStateOf(null) }
    LaunchedEffect(store) { store.load() }
    val kinds = ImagingPresentation.kinds(store.exams)
    // The last exam of a kind can go while the list shows only that kind.
    val kind = chosen?.takeIf { it in kinds && kinds.size > 1 }
    val add = HLTabHeaderAction.add(localizedString("imaging.createTitle"), "imaging.toolbar.add") { showAdd = true }
    val filter = HLTabHeaderAction.filter(identifier = "imaging.toolbar.filter", isSelected = kind != null) {
        Section(localized("imaging.form.modality")) {
            Button(localized("All"), isSelected = kind == null) { chosen = null }
            for (each in kinds) Button(each.label, isSelected = kind == each) { chosen = each }
        }
    }
    val actions = if (store.phase == HLLoadPhase.Loaded) HLTabHeaderActions(listOfNotNull(filter.takeIf { kinds.size > 1 }, add.takeIf { permissions.canAdd })) else HLTabHeaderActions.none
    HLNavigationPage(onBack, Modifier.testTag("imaging.screen"), title = localizedString("imaging.title"), actions = actions) {
        HlPullToRefresh(action = { store.load() }) {
            HLLazyPage {
                when (val phase = store.phase) {
                    HLLoadPhase.Loading -> item(key = "loading") { HLLazyBlock { HLAsyncListSkeletonRows() } }
                    is HLLoadPhase.Error -> item(key = "error") { HLLazyBlock { HLAsyncListErrorRow(phase.retry) } }
                    HLLoadPhase.Empty -> item(key = "empty") { HLLazyBlock { EmptyRows(permissions) { showAdd = true } } }
                    HLLoadPhase.Loaded -> {
                        for (group in ImagingPresentation.yearGroups(ImagingPresentation.exams(store.exams, of = kind))) {
                            hlSection(group.exams, key = { it.id }, headerKey = "year.${group.id}", header = { HLSectionHeader(group.title, rank = HLSectionRank.group) }) { exam ->
                                ExamRow(exam, permissions, store, edit = { editing = exam }, open)
                            }
                        }
                        item(key = "sync") { HLLazyBlock(Modifier.padding(top = HLSpace.sm)) { HLSyncStatusFooter(screenLoading = store.isLoading) } }
                    }
                }
            }
        }
    }
    Sheet(showAdd, { showAdd = false }) { ImagingExamSheet(container, exam = null, permissions) }
    Sheet(editing, { editing = null }) { ImagingExamSheet(container, it, permissions) }
}

@Composable
private fun EmptyRows(permissions: ImagingPermissions, add: () -> Unit) = HlStateFreeArea {
    HLEmptyState(ImagingSymbols.module, localizedString("imaging.title"), Modifier.testTag("imaging.empty")) {
        if (permissions.canAdd) {
            HLButton(localizedString("imaging.addFirst"), Modifier.testTag("imaging.empty.add"), systemImage = "plus", variant = HLButton.Variant.secondary, action = add)
        }
    }
}

/** Edit and delete only for who may manage the record. */
@Composable
private fun ExamRow(exam: ImagingExam, permissions: ImagingPermissions, store: ImagingStore, edit: () -> Unit, open: (Any) -> Unit) {
    val link = @Composable { row: Modifier -> HlRowLink({ open(ImagingExamRoute(exam.id)) }, row.testTag("imaging.list.row")) { ImagingExamRow(exam) } }
    if (!permissions.canManage) return link(Modifier)
    HlRowActions(ImagingExamDetailScreen.deleteAction { store.delete(exam) }, HLRowEdit(localizedString("imaging.editTitle"), edit)) { link(it) }
}

data class ImagingExamRoute(val id: String)

/** Kind, part of the body and side over the day and the clinic, with the number of files. */
@Composable
fun ImagingExamRow(exam: ImagingExam) {
    val count = ImagingPresentation.visibleDocuments(exam).size
    val detail = ImagingPresentation.detail(exam)
    // The figure alone says nothing without the eyes.
    val spoken = listOfNotNull(exam.title, detail, ImagingPresentation.fileCount(exam)).joinToString(", ")
    HLRow(
        exam.title, Modifier.clearAndSetSemantics { contentDescription = spoken }, detail = detail,
        value = if (count > 0) LocaleFormats.current.number(count.toDouble(), 0, 0, LocalLocale.current.platformLocale) else null,
        leading = { HLRowGlyph(ImagingSymbols.module) },
    )
}

fun isImagingRoute(route: Any): Boolean = route == MoreRoute.imaging || route is ImagingExamRoute

/** The pages of the imaging, on whichever stack they were opened. */
@Composable
fun ImagingDestinations(route: Any, container: AppContainer, path: SnapshotStateList<Any>, openRelated: (RelatedLink) -> (() -> Unit)?) = when (route) {
    MoreRoute.imaging -> ImagingScreen(container, onBack = { path.pop() }, open = { path += it })
    is ImagingExamRoute -> ImagingExamDetailScreen(container, route.id, openRelated, onBack = { path.pop() })
    else -> error("no page for $route")
}

// omitted: detailPane, selection, showsDetailBeside: the page beside the list of a wide window
// inlined: listRoot, examRows, pageActions, ImagingRowSwipe: the page and ExamRow
// omitted: HLListDetail, hlHoldsPane, hlPaneRow: the page beside the list of a wide window
// inlined: HLAsyncListScreen, SectionRootHeader, hlSectionRootTitle, HLRowButton, hlFormRowSurface: HLNavigationPage, HLLazyPage and HlRowLink
// inlined: hlDeleteConfirmation, imaging_deletetitle, imaging_deletedescription: ImagingExamDetailScreen.deleteAction
