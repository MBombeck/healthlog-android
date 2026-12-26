package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.CreateShareLinkBody
import dev.healthlog.android.models.ServerCapabilities
import dev.healthlog.android.models.ShareLinkDTO
import dev.healthlog.android.models.ShareLinkSelectionPolicy
import dev.healthlog.android.repositories.ServerCapabilitiesRepository
import dev.healthlog.android.repositories.ShareLinkError
import dev.healthlog.android.repositories.ShareLinkRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException

/** The links for a doctor. What opens a new one is held here until it was handed on, and nowhere else. */
class ShareLinkStore(private val repo: ShareLinkRepository, private val capabilities: ServerCapabilitiesRepository) : LogoutClearable {
    var links: List<ShareLinkDTO> by mutableStateOf(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isCreating by mutableStateOf(false)
        private set
    var error: String? by mutableStateOf(null)
        private set

    /** The refusal behind [error] of the last new link. */
    var failure: HLError? by mutableStateOf(null)
        private set

    /** The new link with its token, its words and its picture. Shown once. */
    private var fresh: ShareLinkDTO? by mutableStateOf(null)

    val freshToken: String?
        get() = fresh?.token

    val freshLinkLabel: String?
        get() = fresh?.label

    val freshPassphrase: String?
        get() = fresh?.passphrase

    val freshShareUrl: String?
        get() = fresh?.shareUrl

    val freshQrUrl: String?
        get() = fresh?.qrUrl

    val freshProtected: Boolean
        get() = fresh?.protected ?: false

    /** Without the ones no link may carry, in the order of the server. */
    var offeredLeaves: List<String> by mutableStateOf(emptyList())
        private set
    var leafVocabulary: Set<String> by mutableStateOf(emptySet())
        private set
    var hasSelectionVocabulary by mutableStateOf(false)
        private set

    /** The server wants to know again who it is. The page asks and tries once more. */
    val stepUp = StepUpRetry()

    val activeLinks: List<ShareLinkDTO>
        get() = links.filter { it.active }

    /** Retired by the server; what they showed has to be chosen anew. */
    val retiredLinks: List<ShareLinkDTO>
        get() = links.filter { it.needsReselection }

    suspend fun load() {
        isLoading = true
        error = null
        try {
            links = repo.list()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = message(`for` = failure, fallback = localized("Couldn't load share links. Please try again."))
        } finally {
            isLoading = false
        }
    }

    /** Without an answer there is nothing to choose, and the page says so. */
    suspend fun loadSelectionVocabulary() {
        val share = tryOrNull { capabilities.fetch() }?.share ?: ServerCapabilities.Share()
        leafVocabulary = share.leafVocabulary
        offeredLeaves = ShareLinkSelectionPolicy.offeredLeaves(from = share.leaves)
        hasSelectionVocabulary = share.hasSelectionVocabulary
    }

    suspend fun create(body: CreateShareLinkBody): Boolean {
        isCreating = true
        error = null
        this.failure = null
        try {
            fresh = repo.create(body, elevation = stepUp.take())
            load()
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            this.failure = failure as? HLError
            error = when {
                failure is ShareLinkError -> failure.userFacingDescription
                failure is HLError && stepUp.requestIfProofRefusal(failure) -> StepUpRetry.requiredMessage
                failure is HLError && failure.leavesOpenWhetherItArrived -> {
                    // Without an address anybody knows. In the list it can be revoked.
                    links = tryOrNull { repo.listAtOnce() } ?: links
                    localized("shareLink.error.maybeCreated")
                }
                else -> message(`for` = failure, fallback = localized("Couldn't create the share link. Please try again."))
            }
            return false
        } finally {
            isCreating = false
        }
    }

    suspend fun revoke(id: String) {
        error = null
        try {
            repo.revoke(id)
            load()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = message(`for` = failure, fallback = localized("Couldn't revoke the share link. Please try again."))
        }
    }

    /** After it was copied or put away. */
    fun clearFreshToken() {
        fresh = null
    }

    fun clearError() {
        error = null
    }

    override fun clearOnLogout() {
        links = emptyList()
        offeredLeaves = emptyList()
        leafVocabulary = emptySet()
        hasSelectionVocabulary = false
        clearFreshToken()
        isLoading = false
        isCreating = false
        error = null
        failure = null
        stepUp.cancel()
    }

    private fun message(`for`: Exception, fallback: String): String = (`for` as? HLError)?.userFacingDescription ?: fallback
}
