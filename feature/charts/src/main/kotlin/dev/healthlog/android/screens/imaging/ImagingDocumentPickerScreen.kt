package dev.healthlog.android.screens.imaging

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLAsyncListErrorRow
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSearchField
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.documents.DocumentKind
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.repositories.DocumentListFilter
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.screens.documents.DocumentLinkRow
import dev.healthlog.android.stores.DocumentsStore
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** The `@State` of the page. */
internal class ImagingDocumentPickerState(private val repo: DocumentsRepository) {
    var documents: List<InboundDocument> by mutableStateOf(emptyList())
        private set
    var isLoading by mutableStateOf(true)
        private set
    var failed by mutableStateOf(false)
        private set
    var query by mutableStateOf("")

    suspend fun reload() {
        isLoading = documents.isEmpty()
        try {
            documents = repo.list(DocumentListFilter(q = query.trim().ifEmpty { null }), limit = 50).documents
            failed = false
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            failed = true
        } finally {
            isLoading = false
        }
    }
}

/** The documents of the vault with a search, those of the wanted kind first. A tap links or unlinks one, and the page stays. */
@Composable
fun ImagingDocumentPickerScreen(repo: DocumentsRepository, vault: DocumentsStore, selected: Set<String>, preferred: DocumentKind = DocumentKind.imaging, onToggle: (ImagingLinkedFile, Boolean) -> Unit) {
    val state = remember(repo) { ImagingDocumentPickerState(repo) }
    var chosen by remember { mutableStateOf(selected) }
    LaunchedEffect(state.query) {
        // A quarter of a second after the last key.
        if (state.query.isNotEmpty()) delay(250.milliseconds)
        state.reload()
    }
    HLForm(Modifier.testTag("imaging.picker")) {
        HLSearchField(localizedString("documents.linkPicker.searchPlaceholder"), state.query, { state.query = it })
        when {
            state.isLoading -> HLAsyncListSkeletonRows()
            state.failed -> HLAsyncListErrorRow { state.reload() }
            state.documents.isEmpty() -> HlStateFreeArea { HLEmptyState("doc.text.magnifyingglass", localizedString("imaging.form.noDocuments")) }
            else -> Section {
                for (document in ImagingDocumentPickerScreen.ordered(state.documents, preferred)) {
                    key(document.id) {
                        val isOn = document.id in chosen
                        DocumentLinkRow(document, vault, isLinked = isOn, modifier = Modifier.testTag("imaging.picker.row")) {
                            chosen = if (isOn) chosen - document.id else chosen + document.id
                            onToggle(ImagingLinkedFile(document.id, document.resolvedTitle, document.documentDate), !isOn)
                        }
                    }
                }
            }
        }
    }
}

object ImagingDocumentPickerScreen {
    fun ordered(documents: List<InboundDocument>, preferred: DocumentKind = DocumentKind.imaging): List<InboundDocument> {
        val (first, rest) = documents.partition { it.kind == preferred }
        return first + rest
    }
}

// inlined: DocumentRowSymbol, documents_card_untitled: DocumentLinkRow
// inlined: debounce, searchDebounce: the LaunchedEffect on the search
// inlined: HLAsyncListErrorRow, HLRowButton, HLRow: HLErrorState and DocumentLinkRow
// inlined: imaging_form_pick: the head of the page in the sheet, named where it is pushed
