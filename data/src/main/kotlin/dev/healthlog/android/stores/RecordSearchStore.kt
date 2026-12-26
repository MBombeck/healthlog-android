package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/**
 * The search over the whole record: what is typed, and the answer to it.
 *
 * It asks once typing pauses, and a newer word cancels the request before it.
 * The hits of the word before stand in for a moment, so nothing blinks between
 * two letters. They go when the answer takes longer than [patience] or the
 * server asks to wait. "No matches" never stands in: it would speak of a word
 * nobody searched for.
 *
 * The words and the hits live in memory only and are never logged. An answer
 * whose [generation] is over is dropped, whether a newer word or a sign-out
 * ended it.
 */
class RecordSearchStore(
    private val repository: RecordSearchRepository,
    /** The shared record the session acts in. */
    private val sharedRecord: () -> AccountAccessEntry? = { null },
    private val pause: Duration = 300.milliseconds,
    private val wait: suspend (Duration) -> Unit = { delay(it) },
) : LogoutClearable {
    sealed interface Phase {
        /** Too little typed to search for. */
        data object Idle : Phase

        /** The answer is on its way and nothing stands in for it. */
        data object Searching : Phase

        /** The server asked to wait; the search goes on by itself. */
        data object Waiting : Phase
        data class Loaded(val answer: RecordSearchAnswer) : Phase
        data object Failed : Phase
    }

    private var typed by mutableStateOf("")
    var query: String
        get() = typed
        set(value) {
            if (value == typed) return
            typed = value
            queryDidChange()
        }

    var phase: Phase by mutableStateOf(Phase.Idle)
        private set

    /** A request is out while an answer is still on the screen. */
    var isRefreshing by mutableStateOf(false)
        private set

    /** The words the answer on the screen belongs to. */
    var answered: String? by mutableStateOf(null)
        private set

    /** The ways into the search go away for the session. */
    var isRefused by mutableStateOf(false)
        private set

    /** The kinds the person opened beyond the first hits. */
    var expanded: Set<RecordSearchKind> by mutableStateOf(emptySet())
        private set

    private var asked: String? by mutableStateOf(null)
    private var generation = 0
    internal var task: Job? = null
        private set
    internal var standInTask: Job? = null
        private set

    val isActive: Boolean get() = query.isNotBlank()

    /** The hits on the screen belong to the word before. */
    val showsEarlierWord: Boolean get() = phase is Phase.Loaded && answered != asked

    // MARK: - Hits

    fun shownHits(of: RecordSearchGroup): List<RecordSearchHit> = if (of.kind in expanded) of.hits else of.hits.take(RecordSearchRepository.firstLimit)

    fun canShowMore(of: RecordSearchGroup): Boolean = of.kind !in expanded && (of.hasMore || of.hits.size > RecordSearchRepository.firstLimit)

    fun isLoadingMore(of: RecordSearchGroup): Boolean = isRefreshing && of.kind in expanded

    /** Opens a group up to the most the server gives. Asks again only while the answer on the screen is the short one. */
    fun showMore(of: RecordSearchGroup) {
        if (showsEarlierWord || !canShowMore(of)) return
        val hasFullAnswer = expanded.isNotEmpty()
        expanded = expanded + of.kind
        if (!hasFullAnswer) ask(after = Duration.ZERO)
    }

    /** Whether a more exact word would help. */
    fun isCutShort(answer: RecordSearchAnswer): Boolean = answer.isTruncated || answer.groups.any { it.hasMore && it.kind in expanded && !isRefreshing }

    // MARK: - Asking

    fun retry() {
        phase = Phase.Searching
        ask(after = Duration.ZERO)
    }

    private fun queryDidChange() {
        val words = RecordSearchRepository.wireQuery(query)
        if (words == null) return reset()
        // A blank at the end is no new search.
        if (words == asked) return
        asked = words
        expanded = emptySet()
        ask(after = pause)
    }

    private fun ask(after: Duration) {
        cancel()
        val words = asked ?: return
        if ((phase as? Phase.Loaded)?.answer?.groups?.isNotEmpty() == true) isRefreshing = true else phase = Phase.Searching
        val isMore = expanded.isNotEmpty()
        val limit = if (isMore) RecordSearchRepository.fullLimit else RecordSearchRepository.firstLimit
        val started = generation
        task = Task {
            try {
                wait(after)
                finish(Phase.Loaded(answer(to = words, limit = limit, generation = started)), started)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                fail(error, isMore, started)
            }
        }
        if (!showsEarlierWord) return
        standInTask = Task {
            wait(after + patience)
            dropEarlierWord(started)
        }
    }

    private fun dropEarlierWord(started: Int) {
        if (started != generation || !showsEarlierWord) return
        isRefreshing = false
        phase = Phase.Searching
    }

    /** One request, and one more when the server asked to wait or the search of another device took the turn. */
    private suspend fun answer(to: String, limit: Int, generation: Int): RecordSearchAnswer = try {
        repository.search(to, limit)
    } catch (error: HLError) {
        val delay = delayBeforeRetry(error) ?: throw error
        hold(isLong = delay > patience, started = generation)
        wait(delay)
        repository.search(to, limit)
    }

    /** Nothing stands in for an answer the server put off, and a wait of some length says so. */
    private fun hold(isLong: Boolean, started: Int) {
        if (started != generation) return
        dropEarlierWord(started)
        if (isLong && phase == Phase.Searching) phase = Phase.Waiting
    }

    private fun finish(next: Phase, started: Int) {
        if (started != generation) return
        standInTask?.cancel()
        isRefreshing = false
        answered = asked
        phase = if (next is Phase.Loaded && sharedRecord() != null) Phase.Loaded(next.answer.forSharedRecord) else next
    }

    private fun fail(error: Exception, isMore: Boolean, started: Int) {
        // A newer word, an emptied field or a sign-out ended this one.
        if (started != generation) return
        if (RecordSearchAvailability.isRefusal(error)) {
            isRefused = true
        } else if (isMore && phase is Phase.Loaded) {
            // The first hits stay, and "Load more" is there to try again.
            expanded = emptySet()
            isRefreshing = false
            return
        }
        finish(Phase.Failed, started)
    }

    private fun cancel() {
        generation += 1
        task?.cancel()
        task = null
        standInTask?.cancel()
        standInTask = null
        isRefreshing = false
    }

    private fun reset() {
        cancel()
        asked = null
        answered = null
        expanded = emptySet()
        phase = Phase.Idle
    }

    override fun clearOnLogout() {
        typed = ""
        reset()
        isRefused = false
    }

    companion object {
        /** How long the hits of the word before stand in for the next ones. */
        val patience = 2.seconds

        fun delayBeforeRetry(error: Throwable): Duration? = when {
            error is HLError.RateLimited -> (error.retryAfter ?: 5.0).coerceIn(1.0, 60.0).seconds
            error is HLError.Server && error.status == 409 -> 1.seconds
            else -> null
        }
    }
}
