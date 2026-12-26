package dev.healthlog.android.screens.documents

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.models.of
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.stores.DocumentChatStore
import dev.healthlog.android.stores.delete
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull

/** What the page of a document opens over itself. It holds the document it was opened on, and the conversation. */
internal class DocumentPageSheet private constructor(val page: Page, val document: InboundDocument, val chat: DocumentChatStore?) {
    enum class Page { chat, conditions, facts }

    companion object {
        fun questions(about: InboundDocument, repository: DocumentsRepository) = DocumentPageSheet(Page.chat, about, DocumentChatStore(repository, about.id))
        fun conditions(of: InboundDocument) = DocumentPageSheet(Page.conditions, of, null)
        fun facts(of: InboundDocument) = DocumentPageSheet(Page.facts, of, null)
    }
}

/** Asking stands on the place of the coach; keeping, sharing and deleting wait in the menu. */
@Composable
internal fun DocumentDetailModel.pageActions(intake: DocumentIntake, leave: () -> Unit): HLTabHeaderActions {
    val context = LocalContext.current
    val browser = LocalUriHandler.current
    val entry = rememberDeleteMenuEntry(HLDeleteAction.confirmed(localizedString("documents.detail.deleteConfirm.title")) { delete(leave) })
    val ask = HLTabHeaderAction.button(
        HLTabHeaderAction.Role.coach, "bubble.left.and.text.bubble.right", localizedString("documents.chat.open"), "documents.chat.open",
    ) { sheet = DocumentPageSheet.questions(document, container.bodyData.documentsRepo) }
    val failed = { actionError = localized("documents.detail.downloadError") }
    val more = HLTabHeaderAction.more(localizedString("documents.action.more"), "documents.detail.menu") {
        // The phone has no "Save to Files" in its share sheet: keeping the file is an entry of its own.
        Button(localized("documents.detail.download"), "square.and.arrow.down", identifier = "documents.detail.download") { intake.save(document, failed) }
        Button(localized("Share"), "square.and.arrow.up", identifier = "documents.detail.share") { Task { DocumentShareFile.share(context, document, store, failed) } }
        document.sourceLink?.let { source ->
            Button(localized("documents.detail.openInSource %@", source.archive.displayName), "arrow.up.right", identifier = "documents.detail.openInSource") { tryOrNull { browser.openUri(source.url.toString()) } }
        }
        HLDeleteMenuItem(entry)
    }
    return HLTabHeaderActions(listOfNotNull(if (canAsk) ask else null, more))
}

@Composable
internal fun DocumentPagePresented(sheet: DocumentPageSheet, model: DocumentDetailModel) {
    when (sheet.page) {
        DocumentPageSheet.Page.chat -> sheet.chat?.let { DocumentChatSheet(it, DocumentRowContent.title(sheet.document)) }
        DocumentPageSheet.Page.conditions -> DocumentConditionLinkEditor(sheet.document.conditionLinks.map { it.episodeId }.toSet(), model.availableEpisodes) { ids ->
            Task { model.applyConditionLinks(ids) }
        }
        DocumentPageSheet.Page.facts -> DocumentFactsReviewSheet(sheet.document, model.container)
    }
}

// inlined: actions, aiAssistEnabled, DocumentPagePresentation: pageActions and DocumentDetailModel
// omitted: leavesPageFree, hlBeside: the questions beside the document of an iPad
// inlined: DocumentPageChrome, commitLinks, presented, sheet, hlPageActions, hlDeleteConfirmation: DocumentDetailScreen
// inlined: documents_card_untitled: DocumentComponents, resolvedDisplayTitle
// omitted: isEmbedded, onDismiss: the page beside the list of an iPad
