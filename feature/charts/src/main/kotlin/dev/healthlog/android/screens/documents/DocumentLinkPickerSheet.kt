package dev.healthlog.android.screens.documents

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLAsyncListErrorRow
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowLayout
import dev.healthlog.android.designsystem.HLSearchField
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.documents.DocumentBulkAction
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.repositories.DocumentListFilter
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.DocumentsStore
import dev.healthlog.android.stores.documentsStore
import dev.healthlog.android.util.Task
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Documents for one condition: a tap links one or takes the link away, at once. The search looks through the whole vault. */
@Composable
fun DocumentLinkPickerSheet(container: AppContainer, episodeId: String, onChange: () -> Unit) {
    val picker = remember { DocumentLinkPicker(container.bodyData.documentsRepo, episodeId) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        if (query.isNotEmpty() || picker.hasRead) delay(DocumentsScreen.searchPause)
        picker.reload(query)
    }
    HLSheetScaffold(localizedString("documents.linkPicker.title"), action = HLSheetAction.done()) {
        HLForm {
            HLSearchField(localizedString("documents.linkPicker.searchPlaceholder"), query, { query = it })
            when {
                picker.isLoading && picker.documents.isEmpty() -> Box(Modifier.fillMaxWidth(), Alignment.Center) { ProgressView() }
                picker.hasFailed -> HLAsyncListErrorRow { picker.reload(query) }
                picker.documents.isEmpty() -> HlStateFreeArea { HLEmptyState("doc.text.magnifyingglass", localizedString("documents.linkPicker.empty")) }
                else -> Section {
                    for (document in picker.documents) {
                        key(document.id) {
                            DocumentLinkRow(document, container.documentsStore, picker.isLinked(document), document.id in picker.busyIds, Modifier.testTag("documents.linkPicker.row")) { Task { if (picker.toggle(document, query)) onChange() } }
                        }
                    }
                }
            }
        }
    }
}

internal class DocumentLinkPicker(private val repo: DocumentsRepository, private val episodeId: String) {
    var documents: List<InboundDocument> by mutableStateOf(emptyList())
        private set
    var isLoading by mutableStateOf(true)
        private set
    var hasFailed by mutableStateOf(false)
        private set
    var busyIds: Set<String> by mutableStateOf(emptySet())
        private set
    var hasRead = false
        private set

    fun isLinked(document: InboundDocument): Boolean = document.conditionLinks.any { it.episodeId == episodeId }

    /** One page: the fifty newest the search finds. */
    suspend fun reload(query: String) {
        isLoading = true
        try {
            documents = repo.list(filter = DocumentListFilter(q = query.trim().take(100).ifEmpty { null }), limit = 50).documents
            hasFailed = false
            hasRead = true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            documents = emptyList()
            hasFailed = true
        } finally {
            isLoading = false
        }
    }

    /** One that does not go leaves its row as it is. */
    suspend fun toggle(document: InboundDocument, query: String): Boolean {
        if (document.id in busyIds) return false
        busyIds = busyIds + document.id
        try {
            repo.bulk(ids = listOf(document.id), action = if (isLinked(document)) DocumentBulkAction.unlinkEpisode else DocumentBulkAction.linkEpisode, episodeId = episodeId)
            reload(query)
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            return false
        } finally {
            busyIds = busyIds - document.id
        }
    }
}

/** A document to link: its picture, its name and day, and a mark once it is linked. */
@Composable
internal fun DocumentLinkRow(document: InboundDocument, store: DocumentsStore, isLinked: Boolean, isBusy: Boolean = false, modifier: Modifier = Modifier, toggle: () -> Unit) =
    HLRowButton(toggle, modifier.semantics { selected = isLinked }) {
        HLRowLayout(
            DocumentRowContent.title(document), subtitle = DocumentFormat.mediumDate(document.displayDate), leading = { DocumentRowSymbol(document, store) },
            trailing = {
                if (isBusy) ProgressView(controlSize = ControlSize.small) else if (isLinked) Image("checkmark", font = Font.hlSubhead.weight(Font.Weight.semibold), foregroundStyle = HLAccent.userBrandTint)
            },
        )
    }

// inlined: debounce: the effect of the search
// inlined: documents_card_untitled: DocumentComponents
