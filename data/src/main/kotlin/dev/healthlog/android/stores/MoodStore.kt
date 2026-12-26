package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.MoodAnalyticsEnrichment
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.MoodEntryPatch
import dev.healthlog.android.models.RatedFactorInput
import dev.healthlog.android.models.ServerMoodLevel
import dev.healthlog.android.repositories.MoodHistoryQuery
import dev.healthlog.android.repositories.MoodListResponse
import dev.healthlog.android.repositories.MoodRepository
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.PendingWithdrawal
import dev.healthlog.android.repositories.isProvisionalEntityID
import dev.healthlog.android.repositories.isWaitingInQueue
import dev.healthlog.android.repositories.restore
import dev.healthlog.android.repositories.withdrawQueuedDelete
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.MoodAnalysisCache
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/** The check-ins of the last year. Every tap is one of its own, never a correction of the last. */
class MoodStore(
    private val repo: MoodRepository,
    /** Offers the way back after a delete and after a tap on a face. */
    private val undoCoordinator: UndoCoordinator? = null,
) : LogoutClearable {
    var entries: List<MoodEntry> by mutableStateOf(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set

    /** The last entry waits in the outbox. [error] says why, and that is no failure of the entry. */
    var isEntryWaiting by mutableStateOf(false)
        private set

    /** The server has answered once. Until then no entries say nothing. */
    var didLoad by mutableStateOf(false)
        private set

    /** What the server left out of the last write, for the page to say. */
    var lastWriteDroppedKeys: List<String> by mutableStateOf(emptyList())
        private set

    /** Counts real changes of [entries]. An analysis names it instead of comparing thousands of entries. */
    var entriesRevision by mutableIntStateOf(0)
        private set

    /** The days as the server counts them. Null until the analysis asked. */
    var dailySeries: MoodAnalyticsEnrichment? by mutableStateOf(null)
        private set

    val analysisCache = MoodAnalysisCache()
    private val revalidationGate = RevalidationGate(ttl = 60.0)

    /** For the widget. */
    var onEntriesDidChange: (() -> Unit)? = null

    /** A mood somebody recorded, landed or waiting. */
    internal var onLogged: ((Int, MedicationsStore.WriteOutcome) -> Unit)? = null

    // MARK: - The one write path for `entries`

    private fun publish(next: List<MoodEntry>) {
        if (next == entries) return
        entries = next
        entriesRevision += 1
    }

    private fun removeEntry(id: String) = publish(entries.filter { it.id != id })

    private fun replaceEntry(id: String, with: MoodEntry) = publish(entries.map { if (it.id == id) with else it })

    private fun insertEntry(entry: MoodEntry, at: Int) = publish(entries.toMutableList().apply { add(at, entry) })

    suspend fun load() {
        isLoading = true
        error = null
        try {
            publish(repo.recent(days = 365))
            revalidationGate.markLoaded()
            // Before the word goes out: an empty list is known to be empty.
            didLoad = true
            onEntriesDidChange?.invoke()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            isLoading = false
        }
    }

    /** A failure keeps the last one. */
    suspend fun loadDailySeries() {
        dailySeries = tryOrNull { repo.dailySeries() } ?: return
    }

    /** Leaves [entries] alone: a filter of the history must not thin out the analysis. */
    suspend fun history(query: MoodHistoryQuery): MoodListResponse = repo.history(query)

    suspend fun revalidateIfStale() {
        if (entries.isEmpty() || revalidationGate.isStale()) load()
    }

    override fun clearOnLogout() {
        publish(emptyList())
        dailySeries = null
        error = null
        isEntryWaiting = false
        lastWriteDroppedKeys = emptyList()
        isLoading = false
        didLoad = false
        revalidationGate.forget()
        onEntriesDidChange?.invoke()
        analysisCache.removeAll()
    }

    // MARK: - Derived accessors

    fun todayEntry(now: Instant = HLClock.now(), calendar: Calendar = Calendar.current): MoodEntry? =
        entries.firstOrNull { calendar.isDate(it.recordedAt, inSameDayAs = now) }

    /** The newest first. */
    fun recents(limit: Int): List<MoodEntry> = entries.sortedByDescending { it.recordedAt }.take(maxOf(0, limit))

    val totalCount: Int
        get() = entries.size

    fun todayCount(now: Instant = HLClock.now(), calendar: Calendar = Calendar.current): Int =
        entries.count { calendar.isDate(it.recordedAt, inSameDayAs = now) }

    /** Gone at once, back when the server refuses. The way back keeps the entry as it was. */
    suspend fun delete(entry: MoodEntry): Boolean {
        val snapshot = entries
        val outcome = MeasurementDeleteOutcome()
        removeEntry(entry.id)
        onEntriesDidChange?.invoke()
        undoCoordinator?.enqueue(localized("undo.mood.removed")) { restoreDeletedEntry(entry, outcome) }
        try {
            repo.delete(entry.id)
            outcome.settle(MeasurementDeleteOutcome.State.landed)
            return true
        } catch (failure: Exception) {
            val known = failure as? HLError
            val stays = known?.shouldPersistToOutbox == true
            outcome.settle(if (stays) MeasurementDeleteOutcome.State.queued else MeasurementDeleteOutcome.State.failed)
            if (!stays) {
                publish(snapshot)
                undoCoordinator?.dismiss(UndoCoordinator.DismissReason.cancelled)
            }
            if (failure is CancellationException) throw failure
            error = failure.asHLError()
            return false
        }
    }

    /**
     * Shown at once, rolled back when the server refuses. A null [score]
     * leaves the level as the server has it, a null [tagKeys] the structured
     * tags.
     */
    suspend fun update(
        entry: MoodEntry,
        score: Int?,
        tags: List<String>,
        tagKeys: List<String>? = null,
        ratedFactors: List<RatedFactorInput>? = null,
        recordedAt: Instant,
        note: String? = null,
        clearsNote: Boolean = false,
    ): Boolean {
        lastWriteDroppedKeys = emptyList()
        val snapshot = entries
        val cleanTags = tags.filter { !it.startsWith("note:") }
        val optimistic = MoodEntry(
            id = entry.id,
            mood = score?.let { ServerMoodLevel.of(score = it) } ?: entry.mood,
            tags = cleanTags,
            tagKeys = tagKeys ?: entry.tagKeys,
            moodLoggedAt = recordedAt,
            source = entry.source,
            note = note,
        )
        replaceEntry(entry.id, with = optimistic)
        onEntriesDidChange?.invoke()
        val patch = MoodEntryPatch.of(score, cleanTags, tagKeys, ratedFactors, recordedAt, note, clearsNote)
        try {
            val saved = repo.update(entry.id, patch)
            replaceEntry(entry.id, with = saved)
            lastWriteDroppedKeys = saved.droppedKeys
            onEntriesDidChange?.invoke()
            return true
        } catch (failure: Exception) {
            // It waits, and the entry says what it will be. iOS 1.7 tells a failure.
            if (failure.isWaitingInQueue) return true
            publish(snapshot)
            onEntriesDidChange?.invoke()
            if (failure is CancellationException) throw failure
            error = failure.asHLError()
            return false
        }
    }

    /** Always a new entry, also when there is one for the day. */
    suspend fun log(score: Int, tags: List<String>, tagKeys: List<String> = emptyList(), note: String?, recordedAt: Instant? = null): Boolean =
        logReturningEntry(score, tags, tagKeys, note, recordedAt) != null

    /** The saved entry, or the one that waits. Null when nothing was kept. */
    suspend fun logReturningEntry(score: Int, tags: List<String>, tagKeys: List<String> = emptyList(), note: String?, recordedAt: Instant? = null): MoodEntry? =
        logReturningOutcome(score, tags, tagKeys, note, recordedAt).entry

    data class MoodLogResult(val entry: MoodEntry?, val outcome: MedicationsStore.WriteOutcome)

    suspend fun logReturningOutcome(
        score: Int,
        tags: List<String>,
        tagKeys: List<String> = emptyList(),
        note: String?,
        recordedAt: Instant? = null,
    ): MoodLogResult {
        lastWriteDroppedKeys = emptyList()
        isEntryWaiting = false
        val id = "local-${UUID.randomUUID().toString().uppercase()}"
        val local = MoodEntry(id = id, recordedAt = recordedAt ?: HLClock.now(), score = score, tags = tags, tagKeys = tagKeys, note = note)
        insertEntry(local, at = 0)
        onEntriesDidChange?.invoke()
        try {
            val saved = repo.log(score, tags, tagKeys, note, recordedAt, localID = local.id)
            replaceEntry(local.id, with = saved)
            lastWriteDroppedKeys = saved.droppedKeys
            onLogged?.invoke(score, MedicationsStore.WriteOutcome.Success)
            return MoodLogResult(saved, MedicationsStore.WriteOutcome.Success)
        } catch (failure: Exception) {
            val refusal = failure as? HLError
            if (refusal?.shouldPersistToOutbox == true) {
                error = refusal
                isEntryWaiting = true
                // The row stays: it waits, and an undo can still take it back.
                onLogged?.invoke(score, MedicationsStore.WriteOutcome.Queued)
                return MoodLogResult(local, MedicationsStore.WriteOutcome.Queued)
            }
            removeEntry(local.id)
            if (failure is CancellationException) throw failure
            val known = failure.asHLError()
            error = known
            return MoodLogResult(null, MedicationsStore.WriteOutcome.Failed(known))
        }
    }

    /** A tap on a face: saved without anything else, with a way back for the wrong one. */
    suspend fun logUndoable(score: Int, recordedAt: Instant? = null): MoodEntry? {
        val saved = logReturningEntry(score, tags = emptyList(), note = null, recordedAt = recordedAt) ?: return null
        undoCoordinator?.enqueue(localized("undo.mood.logged")) { removeLoggedEntry(saved) }
        return saved
    }

    /** Offers no undo of the undo. */
    private suspend fun removeLoggedEntry(entry: MoodEntry) {
        val snapshot = entries
        removeEntry(entry.id)
        onEntriesDidChange?.invoke()
        try {
            repo.delete(entry.id)
        } catch (failure: Exception) {
            if ((failure as? HLError)?.shouldPersistToOutbox != true) {
                publish(snapshot)
                onEntriesDidChange?.invoke()
            }
            if (failure is CancellationException) throw failure
            error = failure.asHLError()
        }
    }

    // MARK: - Delete undo

    /** What the undo does depends on how the delete ended, so it waits for that first. */
    private suspend fun restoreDeletedEntry(entry: MoodEntry, outcome: MeasurementDeleteOutcome) {
        outcome.settled()
        if (outcome.state != MeasurementDeleteOutcome.State.landed && outcome.state != MeasurementDeleteOutcome.State.queued) return
        // Its delete took back the waiting write, so it is recorded again.
        if (OutboxQueue.isProvisionalEntityID(entry.id)) return relogDeletedEntry(entry)
        if (outcome.state == MeasurementDeleteOutcome.State.queued &&
            repo.withdrawQueuedDelete(entry.id) == PendingWithdrawal.Withdrawn(mayHaveLanded = false)
        ) {
            // The server never heard of the delete.
            reinsertChronologically(entry)
            return
        }
        reinsertChronologically(entry)
        try {
            val restored = repo.restore(listOf(entry.id))
            if (restored == 0 && outcome.state == MeasurementDeleteOutcome.State.landed) relogDeletedEntry(entry)
        } catch (failure: Exception) {
            removeEntry(entry.id)
            onEntriesDidChange?.invoke()
            if (failure is CancellationException) throw failure
            error = failure.asHLError()
        }
    }

    /** Records it again at its own time, under a new id. */
    private suspend fun relogDeletedEntry(entry: MoodEntry) {
        val score = entry.score
        if (score == null) {
            // Without a name for its level it would come back saying something nobody said.
            removeEntry(entry.id)
            HLLog.api.warning("Mood undo skipped: the entry's level is unknown to this build and cannot be re-created")
            return
        }
        reinsertChronologically(entry)
        log(score, tags = entry.tags, tagKeys = entry.tagKeys, note = entry.note, recordedAt = entry.recordedAt)
        removeEntry(entry.id)
    }

    private fun reinsertChronologically(entry: MoodEntry) {
        removeEntry(entry.id)
        val place = entries.indexOfFirst { it.recordedAt < entry.recordedAt }
        insertEntry(entry, at = if (place < 0) entries.size else place)
        onEntriesDidChange?.invoke()
    }
}
// omitted: healthKit, writeMood, deleteMood: Health Connect has no record for a state of mind
// omitted: tagExtraction, supportsTagSuggestions, suggestTags: suggests tags with the language model of the iPhone, which has no counterpart
// omitted: replaceEntriesForTesting: tests answer the request instead
// omitted: hasLoadedEntries: for the widget
