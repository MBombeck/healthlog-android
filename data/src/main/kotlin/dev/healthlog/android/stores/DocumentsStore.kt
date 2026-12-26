package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.documents.DocumentConditionLink
import dev.healthlog.android.models.documents.DocumentUploadError
import dev.healthlog.android.models.documents.DocumentUsage
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.models.documents.InboundDocumentDetail
import dev.healthlog.android.repositories.DocumentListFilter
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.DocumentUploads
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.util.characterCount
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.localizedCaseInsensitiveOrder
import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.swiftInt
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlinx.coroutines.CancellationException

/**
 * The vault: its list, how full it is, and what is done with a document. The
 * order is the server's and never changed here.
 *
 * The newest question wins. Every read and every write notes before its first
 * wait which question it belongs to ([DocumentQueryOwner]) and looks again
 * before it shows anything. An answer that comes late is not wrong, but it
 * may answer something nobody asks any more.
 */
class DocumentsStore(
    internal val repository: DocumentsRepository,
    internal val undo: UndoCoordinator? = null,
    /** Keeps a file while it is on its way. */
    internal val uploads: DocumentUploads? = null,
) : LogoutClearable {
    var documents: List<InboundDocument> by mutableStateOf(emptyList())
        internal set
    var usage: DocumentUsage? by mutableStateOf(null)
        internal set
    var nextCursor: String? by mutableStateOf(null)
        internal set

    /** Changed through [applyFilter], so it always starts at the first page. */
    var filter by mutableStateOf(DocumentListFilter())
        internal set

    /** What the list on the screen answers. While it differs from [filter], the list is an old answer. */
    var loadedFilter: DocumentListFilter? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        internal set
    var isLoadingMore by mutableStateOf(false)
        internal set
    var isDisabled by mutableStateOf(false)
        internal set
    var lastError: String? by mutableStateOf(null)
        internal set

    /** Empty: no bar for several at once. */
    var selection: Set<String> by mutableStateOf(emptySet())
        internal set
    var uploadingCount by mutableIntStateOf(0)
        internal set
    var lastUploadError: DocumentUploadError? by mutableStateOf(null)
        internal set

    /** Shines for a moment: the file was there already, and this is it. */
    var highlightedDocumentId: String? by mutableStateOf(null)
        internal set

    /** Moves with every review that was confirmed, so the open page of the document reads itself again. */
    var factsRevision by mutableIntStateOf(0)
        internal set

    /** The preview pictures of the rows. */
    val thumbnails = DocumentThumbnails()

    // @ObservationIgnored
    private var authenticatedSessionRegistry = AuthenticatedSessionLeaseRegistry()
    private var authenticatedSessionOwnerProvider: () -> String? = { "_anonymous" }
    private var ownsAuthenticatedSessionRegistry = true

    /** The newest read. */
    private var queryGeneration = 0L

    /** The newest question: moved by another filter, a sign-out and an area that is switched off, never by a plain reload. */
    private var queryEpoch = 0L

    /** The newest page after the first. By itself, so a reload cannot leave its spinner turning. */
    private var pageGeneration = 0L

    init {
        authenticatedSessionRegistry.activate(ownerID = "_anonymous")
    }

    fun bindAuthenticatedSessionRegistry(registry: AuthenticatedSessionLeaseRegistry, ownerIDProvider: () -> String?) {
        check(ownsAuthenticatedSessionRegistry) { "authenticated registry already bound" }
        authenticatedSessionRegistry.invalidate()
        authenticatedSessionRegistry = registry
        authenticatedSessionOwnerProvider = ownerIDProvider
        ownsAuthenticatedSessionRegistry = false
    }

    internal fun captureAuthenticatedSessionLease(): AuthenticatedSessionLease? {
        val ownerID = authenticatedSessionOwnerProvider()?.trimmingWhitespacesAndNewlines()?.ifEmpty { null } ?: return null
        return authenticatedSessionRegistry.capture(ownerID = ownerID)
    }

    private fun rotateOwnedAuthenticatedSessionBoundary() {
        if (!ownsAuthenticatedSessionRegistry) return
        authenticatedSessionRegistry.invalidate()
        authenticatedSessionRegistry.activate(ownerID = "_anonymous")
    }

    // MARK: - Query ownership

    private fun beginQuery(lease: AuthenticatedSessionLease): DocumentQueryOwner {
        queryGeneration += 1
        return captureOwner(lease)
    }

    /** For what follows the question on the screen instead of replacing it. */
    private fun captureOwner(lease: AuthenticatedSessionLease, cursor: String? = null): DocumentQueryOwner =
        DocumentQueryOwner(generation = queryGeneration, epoch = queryEpoch, filter = filter, cursor = cursor, lease = lease)

    /** Null when nobody is signed in. */
    internal fun captureWriteOwner(): DocumentQueryOwner? = captureAuthenticatedSessionLease()?.let { captureOwner(it) }

    /** May this read still show something? */
    internal suspend fun ownsRead(owner: DocumentQueryOwner): Boolean =
        owner.lease.isCurrent() && owner.epoch == queryEpoch && owner.generation == queryGeneration

    /** A write lives longer than the reload it starts itself. */
    internal suspend fun ownsWrite(owner: DocumentQueryOwner): Boolean = owner.lease.isCurrent() && owner.epoch == queryEpoch

    /** From now on nothing under way may show anything. */
    private fun invalidateQueries() {
        queryEpoch += 1
        queryGeneration += 1
        pageGeneration += 1
    }

    // MARK: - Derived helpers

    /** The episodes with a document, and the one that is filtered by even if its last document just went. */
    val conditionChips: List<DocumentConditionLink>
        get() {
            val chips = usage?.linkedEpisodes.orEmpty().toMutableList()
            val episodeId = filter.episodeId
            if (!episodeId.isNullOrEmpty() && chips.none { it.episodeId == episodeId }) {
                val name = documents.flatMap { it.conditionLinks }.firstOrNull { it.episodeId == episodeId }?.name ?: episodeId
                chips += DocumentConditionLink(episodeId = episodeId, name = name)
            }
            return chips.sortedWith(compareBy(localizedCaseInsensitiveOrder()) { it.name })
        }

    /** The newest first. */
    val years: List<Int>
        get() = (documents.mapNotNull { year(from = it.displayDate) } + listOfNotNull(filter.year)).distinct().sortedDescending()

    /** Not only that nothing fits the filter. */
    val isTrulyEmpty: Boolean
        get() = documents.isEmpty() && !filter.isActive && uploadingCount == 0

    /** What is on the screen answers another question, so it must not stay. A plain reload leaves it. */
    val isReplacingContent: Boolean
        get() = isLoading && loadedFilter != filter

    // MARK: - Load

    /** A second one while the first runs is not held back: the newest always asks, and only its answer counts. */
    suspend fun load() {
        val sessionLease = captureAuthenticatedSessionLease() ?: return
        val owner = beginQuery(sessionLease)
        isLoading = true
        try {
            val fetchedUsage = repository.usage()
            if (!ownsRead(owner)) return
            usage = fetchedUsage
            val page = repository.list(filter = owner.filter)
            if (!ownsRead(owner)) return
            documents = page.documents
            nextCursor = page.nextCursor
            markSnapshot(answering = owner.filter)
            isDisabled = false
            lastError = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (ownsRead(owner)) applyError(error)
        } finally {
            if (ownsRead(owner)) isLoading = false
        }
    }

    suspend fun loadMore() {
        val sessionLease = captureAuthenticatedSessionLease() ?: return
        val cursor = nextCursor
        if (cursor.isNullOrEmpty() || isLoadingMore || isLoading) return
        val owner = captureOwner(sessionLease, cursor = cursor)
        pageGeneration += 1
        val page = pageGeneration
        isLoadingMore = true
        try {
            val fetched = repository.list(filter = owner.filter, cursor = owner.cursor)
            if (!ownsRead(owner)) return
            val known = documents.map { it.id }.toSet()
            documents = documents + fetched.documents.filter { it.id !in known }
            nextCursor = fetched.nextCursor
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (ownsRead(owner)) applyError(error)
        } finally {
            if (page == pageGeneration) isLoadingMore = false
        }
    }

    /** Only how full it is. A failure leaves what was known. */
    suspend fun refreshUsage() {
        val sessionLease = captureAuthenticatedSessionLease() ?: return
        val owner = captureOwner(sessionLease)
        try {
            val fetchedUsage = repository.usage()
            if (ownsRead(owner)) usage = fetchedUsage
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (ownsRead(owner) && DocumentsRepository.isModuleDisabled(error)) applyError(error)
        }
    }

    suspend fun applyFilter(newFilter: DocumentListFilter) {
        invalidateQueries()
        isLoadingMore = false
        filter = newFilter
        nextCursor = null
        load()
    }

    suspend fun clearFilter() = applyFilter(DocumentListFilter())

    // MARK: - Detail / blob passthroughs

    suspend fun detail(id: String): InboundDocumentDetail = underLease { repository.detail(id) }

    suspend fun original(id: String): Pair<ByteArray, HTTPURLResponse> = underLease { repository.original(id) }

    /** Hands back nothing that belongs to a session that ended meanwhile. */
    internal suspend fun <T> underLease(body: suspend (AuthenticatedSessionLease) -> T): T {
        val sessionLease = captureAuthenticatedSessionLease() ?: throw CancellationException("No session")
        return body(sessionLease).also { sessionLease.requireCurrent() }
    }

    // MARK: - Selection

    fun isSelected(id: String): Boolean = id in selection

    fun toggleSelection(id: String) {
        selection = if (id in selection) selection - id else selection + id
    }

    fun clearSelection() {
        selection = emptySet()
    }

    // MARK: - Logout

    override fun clearOnLogout() {
        rotateOwnedAuthenticatedSessionBoundary()
        // First of all: a request under way holds a lease that may still count.
        invalidateQueries()
        standDown()
        thumbnails.wipe()
        isDisabled = false
        isLoading = false
        isLoadingMore = false
    }

    // MARK: - Private

    private fun standDown() {
        documents = emptyList()
        usage = null
        nextCursor = null
        filter = DocumentListFilter()
        markSnapshot(answering = null)
        selection = emptySet()
        uploadingCount = 0
        lastUploadError = null
        highlightedDocumentId = null
        lastError = null
    }

    /** Switched off is no error but another page, and everything of this one goes: a filter or a spinner would point at nothing. */
    internal fun applyError(error: Throwable) {
        if (DocumentsRepository.isModuleDisabled(error)) {
            isDisabled = true
            standDown()
            thumbnails.wipe()
            invalidateQueries()
            isLoading = false
            isLoadingMore = false
            return
        }
        // iOS 1.8.0 shows the error itself here, `server(503, …)`; every other list has a sentence for it.
        lastError = HLError.userFacingText(error)
    }

    /** Only the message. What it speaks of stays selected. */
    fun acknowledgeOutcome() {
        lastError = null
    }

    /** The original could not be read for another app. Said over the list, like every outcome. */
    fun noteDownloadFailed() {
        lastError = localized("documents.detail.downloadError")
    }

    private fun markSnapshot(answering: DocumentListFilter?) {
        loadedFilter = answering
    }

    internal fun replaceDocument(document: InboundDocument) {
        documents = documents.map { if (it.id == document.id) document else it }
    }

    private fun year(from: String): Int? = if (from.characterCount >= 4) from.prefixCharacters(4).swiftInt() else null
}

/** What a read or a write belongs to, noted before its first wait. */
class DocumentQueryOwner(
    val generation: Long,
    val epoch: Long,
    val filter: DocumentListFilter,
    val cursor: String?,
    val lease: AuthenticatedSessionLease,
)

// omitted: seedForTesting: a test fills the store over the network
