package dev.healthlog.android.screens.documents

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.error
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.AICapabilityKey
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.RelatedLinks
import dev.healthlog.android.models.User
import dev.healthlog.android.models.VisitPermissions
import dev.healthlog.android.models.documents.DocumentImagingLink
import dev.healthlog.android.models.documents.DocumentKind
import dev.healthlog.android.models.documents.DocumentStatus
import dev.healthlog.android.models.documents.DocumentSuggestion
import dev.healthlog.android.models.documents.DocumentSummary
import dev.healthlog.android.models.documents.DocumentSummaryMode
import dev.healthlog.android.models.documents.ExtractedFact
import dev.healthlog.android.models.documents.ExtractedFactStatus
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.models.documents.reviewsDocumentFacts
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.repositories.DocumentAIRefusalKind
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.screens.shared.RelatedRecordsSection
import dev.healthlog.android.screens.visits.DocumentVisitSuggestionCard
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.DocumentsStore
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.assistAvailable
import dev.healthlog.android.stores.contentIndexEnabled
import dev.healthlog.android.stores.delete
import dev.healthlog.android.stores.documentExternalAIConsentGranted
import dev.healthlog.android.stores.documentsStore
import dev.healthlog.android.stores.indexContent
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException

/** The `@State` of the page, kept while another page or a sheet lies over it. */
internal class DocumentDetailModel(internal val container: AppContainer, initial: InboundDocument) {
    val store: DocumentsStore = container.documentsStore
    val documentId: String = initial.id

    /** The copy of the list, shown at once while the page reads its own. */
    var document by mutableStateOf(initial)
    var actionError: String? by mutableStateOf(null)
    var availableEpisodes: List<IllnessEpisodeDTO> by mutableStateOf(emptyList())
        private set

    /** What was read from it, for the review and the link into the lab values. */
    var facts: List<ExtractedFact> by mutableStateOf(emptyList())
    var extractionIncomplete by mutableStateOf(false)

    /** Why reading by itself has nothing to show yet. */
    var readNotice: DocumentReadNotice? by mutableStateOf(null)
        private set
    var related: List<RelatedLink> by mutableStateOf(emptyList())
        private set
    var hasReadRelated by mutableStateOf(false)
        private set
    var imagingLinks: List<DocumentImagingLink> by mutableStateOf(emptyList())
        private set
    var isReadingLabValues by mutableStateOf(false)
    var labValuesMessage: String? by mutableStateOf(null)
    var sheet: DocumentPageSheet? by mutableStateOf(null)
    var titleDraft by mutableStateOf(initial.title.orEmpty())
    var titleFocused = false
    var filingDay: LocalDate by mutableStateOf(HLClock.now().atZone(HLClock.zone()).toLocalDate())

    /** The day the field was last set to from the document: only a pick of the person writes. */
    var syncedDay: String? = null
    private var didAttemptAutoIndex = false

    // The help of the AI: a suggestion is a draft, a summary of this page is never stored.
    var suggestion: DocumentSuggestion? by mutableStateOf(null)
    var suggestApplied by mutableStateOf(DocumentAssistApplied())
    var isSuggesting by mutableStateOf(false)
    var suggestError: String? by mutableStateOf(null)
    var summary: DocumentSummary? by mutableStateOf(null)
    var summaryMode: DocumentSummaryMode? by mutableStateOf(null)
    var isSummarising by mutableStateOf(false)
    var summaryError: String? by mutableStateOf(null)

    init {
        syncEditState(initial)
    }

    private val user: User? get() = (container.authStore.phase as? AuthStore.Phase.Authenticated)?.user

    /** Reading values from a document and confirming them: the owner of the record and the guardian of a managed profile. */
    val reviewsFacts: Boolean get() = user?.accountAccess?.reviewsDocumentFacts ?: true
    val labsModuleEnabled: Boolean get() = container.moduleGate.isEnabled(ModuleKey.labs)

    /** The server offers it, the person agreed to it, and the server allows it for this record. */
    val aiAssistEnabled: Boolean get() = store.assistAvailable && mayReadDocuments
    private val mayReadDocuments: Boolean get() = container.documentExternalAIConsentGranted && container.aiCapabilityGate.isAvailable(AICapabilityKey.documentAi)

    /** Documents are read by themselves when their page opens. */
    val contentIndexEnabled: Boolean get() = store.contentIndexEnabled && mayReadDocuments

    /** Away once the summary is there and nothing waits for a word; without one the actions stay in reach. */
    val showsAssistActions: Boolean
        get() = suggestion != null || summaryMode != null || suggestError != null || !(contentIndexEnabled && document.resolvedSummary != null)

    /** The indexed text is what an answer rests on. */
    val canAsk: Boolean get() = aiAssistEnabled && document.hasContentIndex

    /** The day to look for a visit around, null once the document names one and for anyone but the owner of the record. */
    val visitSuggestionDay: Instant?
        get() {
            if (!hasReadRelated || related.any { it.kind == RelatedLink.Kind.encounter } || !VisitPermissions.of(user?.accountAccess?.active).canFileDirectly) return null
            return CalendarDate.localDay(document.displayDate)
        }

    suspend fun appear(leave: () -> Unit) {
        if (container.illnessStore.episodes.isEmpty()) container.illnessStore.load()
        availableEpisodes = container.illnessStore.episodes
        reload(leave)
        autoIndexIfNeeded(leave)
    }

    suspend fun reload(leave: () -> Unit = {}) {
        try {
            val detail = store.detail(documentId)
            document = detail.document
            facts = detail.facts
            extractionIncomplete = detail.extractionIncomplete
            related = detail.related?.items.orEmpty()
            hasReadRelated = detail.related != null
            imagingLinks = detail.imagingLinks.orEmpty()
            syncEditState(detail.document)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (DocumentsRepository.isModuleDisabled(error)) leave() else actionError = localized("documents.detail.loadError")
        }
    }

    /**
     * The first time a page opens its document is read for the search and the
     * questions. One the server found too large is not tried again. A busy reader
     * and a read that was cut off get their sentence, everything else stays quiet.
     */
    private suspend fun autoIndexIfNeeded(leave: () -> Unit) {
        if (didAttemptAutoIndex) return
        didAttemptAutoIndex = true
        if (!contentIndexEnabled || document.hasContentIndex || document.isTooLargeToRead) return
        try {
            store.indexContent(documentId)
            readNotice = null
            reload(leave)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            readNotice = DocumentReadNotice.from(error)
        }
    }

    /** What is being typed stays through a reload. */
    fun syncEditState(document: InboundDocument) {
        if (!titleFocused) titleDraft = document.title.orEmpty()
        filingDay = document.documentDate?.let(DocumentDetailScreen::parseDay) ?: HLClock.now().atZone(HLClock.zone()).toLocalDate()
        syncedDay = filingDay.toString()
    }

    suspend fun delete(leave: () -> Unit) {
        store.delete(document, undoMessage = localized("documents.toast.deleted"))
        leave()
    }
}

/**
 * One stored document: the document itself, what was read from it, then what
 * the person can change. Every change is saved where it is made.
 */
@Composable
fun DocumentDetailScreen(container: AppContainer, document: InboundDocument, openRelated: (RelatedLink) -> (() -> Unit)?, open: (Any) -> Unit, onBack: () -> Unit) {
    val model = rememberPageStore("document") { DocumentDetailModel(container, document) }
    val leave by rememberUpdatedState(onBack)
    LaunchedEffect(model) { model.appear { leave() } }
    OnChange(model.store.factsRevision) { _, _ -> Task { model.reload { leave() } } }
    // The delete in the menu of the bar asks here.
    HlDeleteConfirmation {
        HLNavigationPage(onBack, Modifier.testTag("documents.detail"), title = DocumentRowContent.title(model.document), actions = model.pageActions(documentIntake(container), onBack)) {
            HLPage {
                DocumentPreviewView(model.store, model.document)
                model.SummarySection()
                model.OcrFailedNote()
                if (model.aiAssistEnabled && model.showsAssistActions) model.AssistCard()
                model.LabValuesSection(openLabs = { open(MoreRoute.labs) })
                HLSectionHeader(localizedString("documents.detail.section.details"), rank = HLSectionRank.area)
                model.MetadataCard()
                model.ConditionsCard()
                DocumentImagingExamsCard(model.imagingLinks, container, open)
                model.visitSuggestionDay?.let { DocumentVisitSuggestionCard(model.documentId, it, container.visitsStore) { model.reload { leave() } } }
                RelatedRecordsSection(RelatedLinks.excludingEpisodes(model.related, model.document.conditionLinks.map { it.episodeId }.toSet()), openRelated)
                model.actionError?.let { HLFormErrorText(it) }
            }
        }
    }
    Sheet(model.sheet, { model.sheet = null }) { DocumentPagePresented(it, model) }
}

object DocumentDetailScreen {
    /** The day a document is filed under has no zone: the field runs at UTC midnight, wherever the phone is. */
    val filingPickerZone: ZoneId = ZoneOffset.UTC

    fun parseDay(raw: String): LocalDate? = tryOrNull { LocalDate.parse(raw.take(10)) }

    /** Whether a picked day is a change: not the stored one and not the one the field was only set to. */
    fun shouldCommitDay(picked: String, stored: String?, synced: String?): Boolean = picked != stored && picked != synced

    /**
     * Reading lab values without an AI: the server names the route, labs are on,
     * and it is a lab report with its text on which nothing waits or is approved.
     */
    fun offersLabValuesRead(document: InboundDocument, facts: List<ExtractedFact>, featureOpen: Boolean, labsModuleEnabled: Boolean): Boolean =
        featureOpen && labsModuleEnabled && document.kind == DocumentKind.labResult && document.hasContentIndex && document.status != DocumentStatus.confirmed &&
            facts.none { it.status == ExtractedFactStatus.pending || it.status == ExtractedFactStatus.approved }

    /** One calm sentence for every way the help of the AI can fail, never what a provider said. */
    fun assistErrorMessage(error: Throwable): String = when (DocumentsRepository.aiRefusalKind(error)) {
        DocumentAIRefusalKind.operatorDisabled -> localized("documents.assist.errorOperatorDisabled")
        DocumentAIRefusalKind.recordNotPermitted -> localized("documents.assist.errorRecordNotPermitted")
        DocumentAIRefusalKind.noProvider -> localized("documents.assist.errorProvider")
        DocumentAIRefusalKind.unavailable, null -> when {
            error is HLError.RateLimited -> localized("documents.assist.errorRateLimited")
            else -> DocumentReadNotice.from(error)?.message ?: localized("documents.assist.errorGeneric")
        }
    }
}

// omitted: isEmbedded, indexesOnOpen, externalSheet, columnHeader, listedRevision, HLColumnHeader: the page beside the list of an iPad
// inlined: DocumentPageChrome, DocumentPagePresentation, pageSheet: DocumentDetailScreen
// inlined: documentAICapable: mayReadDocuments
// inlined: filingPickerTimeZone, pickerDay, formatDay, wireDay: filingPickerZone, and LocalDate, which is the day of the wire
// inlined: applyConditionLinks, canAskDocument, filingDate, isLoading, serverFeatureKeys, syncedDayKey, uploadedText: DocumentDetailModel and DocumentDetailScreen+Sections
// inlined: documents_card_untitled: DocumentComponents
// inlined: documents_detail_downloaderror: DocumentDetailScreen+Bar
// inlined: documents_detail_uploadedmeta, documents_detail_saveerror: DocumentDetailScreen+Sections
