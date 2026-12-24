package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.CoachConversationDetailDTO
import dev.healthlog.android.models.CoachConversationSummaryDTO
import dev.healthlog.android.repositories.CoachConversationHistoryRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

/** Earlier conversations, a page at a time, and the one that is open. */
class CoachConversationHistoryStore(private val repo: CoachConversationHistoryRepository) : LogoutClearable {
    var conversations: List<CoachConversationSummaryDTO> by mutableStateOf(emptyList())
        private set
    var selected: CoachConversationDetailDTO? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isLoadingDetail by mutableStateOf(false)
        private set

    /** The operator switched the coach off. */
    var isCoachDisabled by mutableStateOf(false)
        private set
    var error: String? by mutableStateOf(null)
        private set

    /** Beside [error], so it does not cover the list. */
    var deleteError: String? by mutableStateOf(null)
        private set

    /** Only then "none yet" is true. */
    var didLoad by mutableStateOf(false)
        private set
    var nextCursor: String? by mutableStateOf(null)
        private set

    val isEmpty: Boolean
        get() = conversations.isEmpty()

    val canLoadMore: Boolean
        get() = nextCursor != null

    suspend fun load() {
        isLoading = true
        error = null
        try {
            val page = repo.list()
            conversations = page.conversations
            nextCursor = page.nextCursor
            isCoachDisabled = false
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (failure is HLError.AiUnavailable) {
                isCoachDisabled = true
                conversations = emptyList()
                nextCursor = null
            } else {
                error = message(`for` = failure, fallback = localized("Couldn't load your past conversations. Please try again."))
            }
        } finally {
            isLoading = false
            didLoad = true
        }
    }

    suspend fun loadMore() {
        val cursor = nextCursor
        if (cursor == null || isLoading) return
        isLoading = true
        error = null
        try {
            val page = repo.list(cursor = cursor)
            conversations = conversations + page.conversations
            nextCursor = page.nextCursor
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (failure is HLError.AiUnavailable) isCoachDisabled = true
            else error = message(`for` = failure, fallback = localized("Couldn't load more conversations. Please try again."))
        } finally {
            isLoading = false
        }
    }

    suspend fun openConversation(id: String) {
        isLoadingDetail = true
        error = null
        try {
            selected = repo.detail(id)
            isCoachDisabled = false
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (failure is HLError.AiUnavailable) {
                isCoachDisabled = true
                selected = null
            } else {
                error = message(`for` = failure, fallback = localized("Couldn't open that conversation. Please try again."))
            }
        } finally {
            isLoadingDetail = false
        }
    }

    /** Gone at once, and back at its place when the server did not do it. */
    suspend fun deleteConversation(id: String) {
        val index = conversations.indexOfFirst { it.id == id }
        if (index < 0) return
        val removed = conversations[index]
        conversations = conversations - removed
        if (selected?.id == id) selected = null
        deleteError = null
        fun putBack() {
            conversations = conversations.toMutableList().apply { add(minOf(index, size), removed) }
        }
        try {
            repo.deleteConversation(id)
        } catch (cancellation: CancellationException) {
            // `didLoad` goes with the account.
            if (didLoad) putBack()
            throw cancellation
        } catch (_: Exception) {
            putBack()
            deleteError = localized("Couldn't delete that conversation. Please try again.")
        }
    }

    fun clearError() {
        error = null
    }

    fun clearDeleteError() {
        deleteError = null
    }

    override fun clearOnLogout() {
        conversations = emptyList()
        selected = null
        nextCursor = null
        error = null
        deleteError = null
        isLoading = false
        isLoadingDetail = false
        isCoachDisabled = false
        didLoad = false
    }

    private fun message(`for`: Exception, fallback: String): String = (`for` as? HLError)?.userFacingDescription ?: fallback
}
