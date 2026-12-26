package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.LifeEvent
import dev.healthlog.android.models.LifeEventWrite
import dev.healthlog.android.repositories.LifeEventsRepository
import dev.healthlog.android.screens.timeline.TimelineGap
import dev.healthlog.android.screens.timeline.emptyLanes
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException

/**
 * The life events behind the marks of the timeline and what its empty lanes
 * lack. The marks themselves come with the answer of the timeline; this reads a
 * whole event only when the person opens one. Held by [TimelineStore], so it
 * goes with the session.
 */
class TimelineLifeEvents(private val repository: LifeEventsRepository) {
    /** The lanes that are empty; none until the server said so. */
    var gaps: List<TimelineGap> by mutableStateOf(emptyList())
        private set
    private var hasReadGaps = false

    /** Read once for each visit and again after a change. A refusal or a failure shows nothing: the hints are an extra, never an error. */
    suspend fun loadGaps(again: Boolean = false) {
        if (hasReadGaps && !again) return
        hasReadGaps = true
        try {
            gaps = repository.readiness().emptyLanes
        } catch (cancellation: CancellationException) {
            hasReadGaps = false
            throw cancellation
        } catch (error: Exception) {
            if (error is HLError.Canceled) hasReadGaps = false
        }
    }

    /** The whole event behind a mark, null when it is gone or cannot be read. */
    suspend fun event(id: String): LifeEvent? = tryOrNull { repository.list() }?.firstOrNull { it.id == id }

    /** What a write came to. */
    sealed interface Outcome {
        data object Done : Outcome
        data class Failed(val sentence: String) : Outcome
    }

    /** [landed] hands over the event the server filed, [body] or an earlier try ([CreateAttempt]). */
    suspend fun create(body: LifeEventWrite, attempt: CreateAttempt<LifeEventWrite>, landed: (LifeEvent) -> Unit = {}): Outcome =
        write(fallback = "lifeEvents.saveFailed") { repository ->
            landed(attempt.send(body) { wanted, key -> repository.create(wanted, idempotencyKey = key) })
        }

    /** An empty edit is no request. */
    suspend fun update(id: String, patch: LifeEventWrite): Outcome =
        if (patch.isEmpty) Outcome.Done else write(fallback = "lifeEvents.saveFailed") { it.update(id = id, patch = patch) }

    /** An event that is already gone counts as deleted. */
    suspend fun delete(id: String): Outcome = write(fallback = "lifeEvents.deleteFailed") { repository ->
        try {
            repository.delete(id = id)
        } catch (error: HLError.Server) {
            if (!error.refuses(404)) throw error
        }
    }

    private suspend fun write(fallback: String, send: suspend (LifeEventsRepository) -> Unit): Outcome = try {
        send(repository)
        Outcome.Done
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        // Neither the title nor the note may stand in a log, and neither is in what the server says.
        HLLog.ui.error("Life event write failed: ${error::class.simpleName}")
        Outcome.Failed(if (error is HLError.Server && !error.fromElsewhere && error.status in 400..499) localized(fallback) else HLError.userFacingText(error))
    }
}

// omitted: writesAllowed, held: the demonstration that ships inside the iPhone app; this app has none
