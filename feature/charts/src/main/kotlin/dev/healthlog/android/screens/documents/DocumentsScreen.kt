package dev.healthlog.android.screens.documents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.FeatureDisabledCard
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAsyncListErrorRow
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLazyBlock
import dev.healthlog.android.designsystem.HLLazyPage
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLLoadMoreRow
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowShare
import dev.healthlog.android.designsystem.HLSearchField
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlBottomBar
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.HlRowActions
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.hlSection
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.repositories.RecordSettingsRepository
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.DocumentsStore
import dev.healthlog.android.stores.ModuleOptInPresentation
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.delete
import dev.healthlog.android.stores.documentsStore
import dev.healthlog.android.stores.load
import dev.healthlog.android.stores.optInPresentation
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** The `@State` of the list, kept while a document lies over it. */
internal class DocumentsListState(private val container: AppContainer, val intake: DocumentIntake, private val preselectedEpisodeId: String?) {
    val store: DocumentsStore = container.documentsStore
    var searchText by mutableStateOf(store.filter.q.orEmpty())
    var selectionMode by mutableStateOf(false)
        private set
    var showUpload by mutableStateOf(false)

    fun toggleSelectionMode() {
        selectionMode = !selectionMode
        if (!selectionMode) store.clearSelection()
    }

    /** The switch of the area, and what the last answer of the server said of it. */
    val isModuleAvailable: Boolean get() = container.moduleGate.isEnabled(ModuleKey.inboundDocuments) && !store.isDisabled

    /** Null while the person can switch the area on. */
    val moduleOffReason: String? get() = (container.moduleGate.optInPresentation(ModuleKey.inboundDocuments) as? ModuleOptInPresentation.Explain)?.reason

    val isGuardianOfManagedProfile: Boolean get() = ManagedProfileContext.isGuardian((container.authStore.phase as? AuthStore.Phase.Authenticated)?.user?.accountAccess)

    /** While another question is asked the rows of the last one do not stay. A plain reload leaves them. */
    val phase: HLLoadPhase
        get() = when {
            store.isReplacingContent -> HLLoadPhase.Loading
            store.documents.isNotEmpty() -> HLLoadPhase.Loaded
            store.isLoading || store.loadedFilter == null && store.lastError == null -> HLLoadPhase.Loading
            store.lastError != null -> HLLoadPhase.Error { store.load() }
            else -> HLLoadPhase.Empty
        }

    suspend fun appear() {
        if (preselectedEpisodeId != null && store.filter.episodeId == null) store.applyFilter(store.filter.copy(episodeId = preselectedEpisodeId)) else store.load()
    }

    suspend fun search() {
        val query = searchText.trim().take(100).ifEmpty { null }
        if (query == store.filter.q) return
        delay(DocumentsScreen.searchPause)
        store.applyFilter(store.filter.copy(q = query))
    }

    fun clearFilter() {
        searchText = ""
        Task { store.clearFilter() }
    }

    suspend fun enable() {
        container.moduleGate.setEnabled(ModuleKey.inboundDocuments, enabled = true)
        store.load()
    }

    suspend fun delete(document: InboundDocument) = store.delete(document, undoMessage = localized("documents.toast.deleted"))
    val target: DocumentIntake.Target get() = DocumentIntake.Target(preselectedEpisodeId)
}

/** The vault: every stored document, newest first, with its search and its filter. */
@Composable
fun DocumentsScreen(container: AppContainer, onBack: () -> Unit, open: (Any) -> Unit, preselectedEpisodeId: String? = null) {
    val intake = documentIntake(container)
    val state = rememberPageStore("documents") { DocumentsListState(container, intake, preselectedEpisodeId) }
    val store = state.store
    LaunchedEffect(state) { state.appear() }
    LaunchedEffect(state.searchText) { state.search() }
    LaunchedEffect(DocumentFormat.hasProcessingDocument(store.documents), intake.completed) { store.pollWhileProcessing() }
    val isAvailable = state.isModuleAvailable
    val currentOpen by rememberUpdatedState(open)
    val content = remember(state) { movableContentOf { DocumentsList(state, container) { currentOpen(it) } } }
    // The question about several documents is asked around the bar at the lower edge too.
    HlDeleteConfirmation {
        HLNavigationPage(onBack, Modifier.testTag("documents.screen"), title = localizedString("documents.list.title"), actions = if (isAvailable) state.pageActions() else HLTabHeaderActions.none) {
            val reason = state.moduleOffReason
            when {
                isAvailable -> if (state.selectionMode && store.selection.isNotEmpty()) HlBottomBar(bar = { DocumentBulkBar(store) }) { content() } else content()
                reason != null -> HLPage { FeatureDisabledCard(variant = FeatureDisabledCard.Variant.hero, reason = reason) }
                else -> HLPage { DocumentsOptInView { state.enable() } }
            }
        }
    }
    // What the camera or another app brought waits for a word, also after the lock had taken the sheet away.
    val showsUpload = isAvailable && (state.showUpload || intake.wantsSheet && !intake.isUploading)
    Sheet(showsUpload, { state.showUpload = false }) { DocumentUploadSheet(container, if (state.showUpload) state.target else intake.target, intake) }
}

object DocumentsScreen {
    /** A quarter of a second after the last key. */
    val searchPause: Duration = 250.milliseconds

    /** The server says nothing when a fresh document is read: ask for about a minute, then stop. */
    const val maxProcessingPollAttempts = 15
    val processingPollInterval: Duration = 4.seconds
}

private suspend fun DocumentsStore.pollWhileProcessing() {
    repeat(DocumentsScreen.maxProcessingPollAttempts) {
        if (!DocumentFormat.hasProcessingDocument(documents)) return
        delay(DocumentsScreen.processingPollInterval)
        if (!DocumentFormat.hasProcessingDocument(documents)) return
        load()
    }
}

/** The filter with the choosing of several, and adding. While choosing, one check mark ends it. */
@Composable
private fun DocumentsListState.pageActions(): HLTabHeaderActions {
    if (selectionMode) {
        return HLTabHeaderActions(
            HLTabHeaderAction.button(HLTabHeaderAction.Role.select, "checkmark", localizedString("documents.selection.done"), "documents.toolbar.select", action = ::toggleSelectionMode),
        )
    }
    return HLTabHeaderActions(
        HLTabHeaderAction.filter(localizedString("documents.filter.groupLabel"), "documents.toolbar.filter", isSelected = store.filter.isActive) {
            Button(localized("documents.selection.select"), "checklist", identifier = "documents.toolbar.select", action = ::toggleSelectionMode)
            DocumentFilterMenu(store.filter, store.conditionChips, store.years, apply = { next -> Task { store.applyFilter(next) } }, clear = ::clearFilter)
        },
        HLTabHeaderAction.add(localizedString("documents.pageUpload"), "documents.toolbar.upload") { showUpload = true },
    )
}

// MARK: - List

@Composable
private fun DocumentsList(state: DocumentsListState, container: AppContainer, open: (Any) -> Unit) = HlPullToRefresh(action = { state.store.load() }) {
    val store = state.store
    HLLazyPage(Modifier.testTag("documents.list")) {
        item(key = "search") { HLLazyBlock(Modifier.padding(bottom = HLLayout.cardGap)) { HLSearchField(localizedString("documents.filter.searchPrompt"), state.searchText, { state.searchText = it }) } }
        when (val phase = state.phase) {
            HLLoadPhase.Loading -> item(key = "loading") {
                HLLazyBlock {
                    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                        // The shape of the rows alone does not say that the newest question is still being answered.
                        Box(Modifier.fillMaxWidth(), Alignment.Center) { HLInlineProgress(localizedString("documents.list.loading"), Modifier.testTag("documents.list.loading")) }
                        HLAsyncListSkeletonRows()
                    }
                }
            }
            is HLLoadPhase.Error -> item(key = "error") { HLLazyBlock { HLAsyncListErrorRow(phase.retry) } }
            HLLoadPhase.Empty -> {
                uploadProgress(state)
                item(key = "empty") { HLLazyBlock { EmptyRows(state) } }
                recentlyDeleted(state, open)
            }
            HLLoadPhase.Loaded -> loadedRows(state, container, open)
        }
    }
}

private fun LazyListScope.loadedRows(state: DocumentsListState, container: AppContainer, open: (Any) -> Unit) {
    val store = state.store
    uploadProgress(state)
    store.lastError?.let { message -> item(key = "outcome") { HLLazyBlock(Modifier.padding(bottom = HLLayout.cardGap)) { Section { DocumentOutcomeBanner(message, "documents.outcome.banner", store::acknowledgeOutcome) } } } }
    store.usage?.takeIf { it.usedFraction >= DocumentUsageBar.nearFull }?.let { item(key = "usage") { HLLazyBlock(Modifier.padding(bottom = HLLayout.cardGap)) { Section { DocumentUsageBar(it) } } } }
    if (state.isGuardianOfManagedProfile) {
        item(key = "managed") { HLLazyBlock(Modifier.padding(bottom = HLLayout.cardGap)) { ManagedProfileDocumentSettingsSection(remember(container) { RecordSettingsRepository(container.api) }) } }
    }
    if (store.filter.isActive) item(key = "filtered") { HLLazyBlock(Modifier.padding(bottom = HLLayout.cardGap)) { Section { ActiveFilterRow(state::clearFilter) } } }
    hlSection(store.documents, key = { it.id }) { document -> DocumentListRow(document, state, open) }
    if (store.nextCursor != null) {
        // The last row asks for the next page by itself.
        item(key = "more") { HLLazyBlock { HLLoadMoreRow(hasMore = true, isLoading = store.isLoadingMore, trigger = HLLoadMoreRow.Trigger.onAppear, rows = store.documents.size) { Task { store.loadMore() } } } }
    }
    recentlyDeleted(state, open)
    item(key = "sync") { HLLazyBlock(Modifier.padding(top = HLSpace.sm)) { HLSyncStatusFooter(screenLoading = store.isLoading) } }
}

@Composable
private fun DocumentListRow(document: InboundDocument, state: DocumentsListState, open: (Any) -> Unit) {
    val store = state.store
    val context = LocalContext.current
    val isSelected = store.isSelected(document.id)
    if (state.selectionMode) {
        HLRowButton({ store.toggleSelection(document.id) }, Modifier.testTag("documents.list.row").semantics { selected = isSelected }) {
            DocumentCardRow(document, store, selectionMode = true, isSelected, isHighlighted = store.highlightedDocumentId == document.id)
        }
        return
    }
    val share = HLRowShare { Task { DocumentShareFile.share(context, document, store, failed = store::noteDownloadFailed) } }
    // A document takes its links and its summary along: asked first.
    HlRowActions(HLDeleteAction.confirmed(localizedString("documents.detail.deleteConfirm.title")) { state.delete(document) }, share = share) { row ->
        HlRowLink({ open(DocumentRoute(document)) }, row.testTag("documents.list.row")) { DocumentCardRow(document, store, isHighlighted = store.highlightedDocumentId == document.id) }
    }
}

/** What another app shared or the camera took is on its way, also when the sheet is closed already. */
private fun LazyListScope.uploadProgress(state: DocumentsListState) {
    if (!state.intake.isUploading) return
    item(key = "uploading") {
        HLLazyBlock(Modifier.padding(bottom = HLLayout.cardGap)) { Section { Box(Modifier.fillMaxWidth(), Alignment.Center) { HLInlineProgress(localizedString("documents.upload.uploading"), Modifier.testTag("documents.drop.uploading")) } } }
    }
}

/** Why something did not go through. What could not be done stays selected, so the bar below is the way to try again. */
@Composable
internal fun DocumentOutcomeBanner(message: String, identifier: String, dismiss: () -> Unit) = Row(
    Modifier.fillMaxWidth().testTag(identifier), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically,
) {
    Image("exclamationmark.triangle.fill", Modifier.clearAndSetSemantics {}, Font.hlCaption, HLColor.statusBad)
    Text(message, Modifier.weight(1f), font = Font.hlCaption, foregroundStyle = HLText.primary)
    HLLinkButton(localizedString("documents.outcome.dismiss"), Modifier.width(IntrinsicSize.Max), alignment = HLLinkButton.Alignment.leading, action = dismiss)
}

@Composable
private fun ActiveFilterRow(clear: () -> Unit) = Row(Modifier.fillMaxWidth().testTag("documents.filter.active"), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
    Image("line.3.horizontal.decrease.circle.fill", Modifier.clearAndSetSemantics {}, HLTextRole.rowSubtitle.font, HLText.secondary)
    Text(localizedString("documents.filter.activeLabel"), HLTextRole.rowSubtitle, Modifier.weight(1f))
    HLLinkButton(localizedString("documents.filter.clear"), Modifier.width(IntrinsicSize.Max), alignment = HLLinkButton.Alignment.leading, action = clear)
}

@Composable
private fun EmptyRows(state: DocumentsListState) = HlStateFreeArea {
    if (state.store.filter.isActive) {
        HLEmptyState("line.3.horizontal.decrease.circle", localizedString("documents.empty.noMatchesTitle")) {
            HLButton(localizedString("documents.filter.clear"), systemImage = "xmark", variant = HLButton.Variant.secondary, action = state::clearFilter)
        }
    } else {
        HLEmptyState("folder", localizedString("documents.empty.title"), message = localizedString("documents.empty.description")) {
            HLButton(localizedString("documents.empty.add"), Modifier.testTag("documents.empty.add"), systemImage = "plus", variant = HLButton.Variant.secondary) { state.showUpload = true }
        }
    }
}

private fun LazyListScope.recentlyDeleted(state: DocumentsListState, open: (Any) -> Unit) {
    val count = state.store.usage?.deletedCount?.takeIf { RecentlyDeletedDocumentsLink.isOffered(state.store.usage) } ?: return
    item(key = "deleted") { HLLazyBlock { RecentlyDeletedDocumentsLink(count) { open(RecentlyDeletedDocumentsRoute) } } }
}

/** Where the area is switched off and the person can switch it on. */
@Composable
fun DocumentsOptInView(onEnable: suspend () -> Unit) {
    var isEnabling by remember { mutableStateOf(false) }
    HlStateFreeArea {
        HLEmptyState("folder.badge.plus", localizedString("documents.optIn.title"), message = localizedString("documents.optIn.description")) {
            HLButton(localizedString("documents.optIn.action"), Modifier.testTag("documents.optIn.enable"), systemImage = "checkmark.circle", variant = HLButton.Variant.secondary, isLoading = isEnabling) {
                isEnabling = true
                Task {
                    try {
                        onEnable()
                    } finally {
                        isEnabling = false
                    }
                }
            }
        }
    }
}

// MARK: - Pages

/** The vault narrowed to one condition, from its page. */
data class EpisodeDocumentsRoute(val episodeId: String)

fun isDocumentsRoute(route: Any): Boolean = route == MoreRoute.documents || route is EpisodeDocumentsRoute || route is DocumentRoute || route == RecentlyDeletedDocumentsRoute

/** The pages of the vault, on whichever stack they were opened. */
@Composable
fun DocumentsDestinations(route: Any, container: AppContainer, path: SnapshotStateList<Any>, openRelated: (RelatedLink) -> (() -> Unit)?) {
    val open: (Any) -> Unit = { path += it }
    val onBack: () -> Unit = { path.pop() }
    when (route) {
        MoreRoute.documents -> DocumentsScreen(container, onBack, open)
        is EpisodeDocumentsRoute -> DocumentsScreen(container, onBack, open, preselectedEpisodeId = route.episodeId)
        is DocumentRoute -> DocumentDetailScreen(container, route.document, openRelated, open, onBack)
        RecentlyDeletedDocumentsRoute -> RecentlyDeletedDocumentsScreen(container.documentsStore, onBack)
        else -> error("no page for $route")
    }
}

// omitted: paneSelection, showsDetailBeside, pageSheet, detailPane, paneDocument, paneActions, questionsFollowDocument, canAsk, HLListDetail, hlHoldsPane: the page beside the list of an iPad
// inlined: isImportingDrop, failedDrop, dropFinished, explainFailedDrop, uploadSheetClosed, dropProgress: DocumentIntake and uploadProgress
// inlined: enabledBody, listBody, bulkBar, onAppear, deleteRow, debounceSearch, startProcessingPollIfNeeded: above
// inlined: DocumentsScreenFactory: the store always stands in the container
// omitted: DocumentPagePresented: the page beside the list of an iPad
// omitted: SectionRootHeader, hlSectionRootTitle, hlCenteredOnReadableWidth: the heading and the width of a page that is a tab of a side bar
// inlined: HLAsyncListScreen, hlFreeAreaListRow, HLSpace.lg 0 of 4: the phases above and HLLazyBlock with its margin
// inlined: HLSpace.xs 2 of 6: the gap of the filter row is that of its chips
// inlined: documents_detail_downloaderror: DocumentDetailScreen+Bar
