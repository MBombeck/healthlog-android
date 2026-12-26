package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.cache.SWRState
import dev.healthlog.android.models.MeasurementReminderCreate
import dev.healthlog.android.models.MeasurementReminderEvent
import dev.healthlog.android.models.MeasurementReminderHistoryPage
import dev.healthlog.android.models.MeasurementReminderRow
import dev.healthlog.android.models.MeasurementReminderUpdate
import dev.healthlog.android.repositories.MeasurementReminderRepository
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.RawRepresentable
import kotlinx.coroutines.CancellationException

/**
 * The reminders of check-ups. Every row is one the server sent: while a "done"
 * or a "skip" is on its way the old one stays, and [pendingAction] says that
 * something happens. Only a delete shows at once.
 */
class MeasurementRemindersStore(private val repo: MeasurementReminderRepository, private val swr: SWRCoordinator? = null) : LogoutClearable {
    var reminders: List<MeasurementReminderRow> by mutableStateOf(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)

    /** By the id of the reminder. */
    var pendingAction: Map<String, MeasurementReminderAction> by mutableStateOf(emptyMap())
        private set

    /** Nothing for one whose history nobody opened. */
    var ledgers: Map<String, MeasurementReminderLedger> by mutableStateOf(emptyMap())
        private set

    /** What the server refused with a 404: a reminder of an appointment takes none of it, and nothing in the row says that it is one. */
    var unsupportedActions: Map<String, Set<MeasurementReminderAction>> by mutableStateOf(emptyMap())
        private set

    override fun clearOnLogout() {
        reminders = emptyList()
        isLoading = false
        pendingAction = emptyMap()
        ledgers = emptyMap()
        unsupportedActions = emptyMap()
        error = null
    }

    // MARK: - Load / refresh

    /** [force] is the pull on the page. */
    suspend fun load(force: Boolean = false) {
        isLoading = true
        try {
            if (swr == null) {
                reminders = repo.list()
                error = null
                return
            }
            swr.observe<List<MeasurementReminderRow>>(CacheKey.MeasurementReminders, forceRevalidate = force) { repo.list() }.collect { state ->
                when (state) {
                    is SWRState.Empty -> Unit
                    is SWRState.Cached -> reminders = state.value
                    is SWRState.Fresh -> {
                        reminders = state.value
                        error = null
                    }
                    is SWRState.Failed -> {
                        state.lastKnown?.let { reminders = it }
                        if (!state.error.isUnanswered) reminders = emptyList()
                        error = state.error
                    }
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            isLoading = false
        }
    }

    // MARK: - Mutations

    /** The row the server filed, null when it did not take it. */
    suspend fun create(body: MeasurementReminderCreate, attempt: CreateAttempt<MeasurementReminderCreate>): MeasurementReminderRow? {
        var filed: MeasurementReminderRow? = null
        return if (changeAndReload { filed = attempt.send(body) { sent, key -> repo.create(sent, idempotencyKey = key) } }) filed else null
    }

    /** An edit that changed nothing sends nothing: an older server would move an overdue check-up on. */
    suspend fun update(id: String, patch: MeasurementReminderUpdate): Boolean {
        if (patch.isEmpty) {
            error = null
            return true
        }
        return changeAndReload { repo.update(id = id, patch = patch) }
    }

    /** When it is due next is the server's to say, so the list is read again. */
    private suspend fun changeAndReload(write: suspend () -> Unit): Boolean = try {
        write()
        swr?.invalidate(listOf(CacheKey.MeasurementReminders))
        load(force = true)
        error = null
        true
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        error = failure.asHLError()
        false
    }

    suspend fun satisfy(id: String): Boolean {
        if (reminders.none { it.id == id }) return false
        return run(MeasurementReminderAction.satisfy, id = id) { true to repo.satisfy(id = id) }.succeeded
    }

    suspend fun complete(id: String): Boolean {
        if (reminders.none { it.id == id }) return false
        return run(MeasurementReminderAction.complete, id = id) { repo.complete(id = id).let { it.completed to it.reminder } }.succeeded
    }

    suspend fun delete(id: String): Boolean {
        val snapshot = reminders
        reminders = snapshot.filter { it.id != id }
        return try {
            repo.delete(id = id)
            writeThrough()
            error = null
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            reminders = snapshot
            error = failure.asHLError()
            false
        }
    }

    private suspend fun writeThrough() {
        swr?.writeThrough(CacheKey.MeasurementReminders, reminders)
    }

    // MARK: - Skip, snooze and the completion ledger

    fun ledger(`for`: String): MeasurementReminderLedger = ledgers[`for`] ?: MeasurementReminderLedger()

    /** Until the server refused it. */
    fun supports(action: MeasurementReminderAction, id: String): Boolean = action !in unsupportedActions[id].orEmpty()

    suspend fun skip(id: String): MeasurementReminderActionOutcome {
        if (reminders.none { it.id == id }) return MeasurementReminderActionOutcome.Failed(HLError.Unknown("unknown reminder"))
        return run(MeasurementReminderAction.skip, id = id) { repo.skip(id = id).let { it.skipped to it.reminder } }
    }

    suspend fun snooze(id: String, until: String): MeasurementReminderActionOutcome {
        if (reminders.none { it.id == id }) return MeasurementReminderActionOutcome.Failed(HLError.Unknown("unknown reminder"))
        return run(MeasurementReminderAction.snooze, id = id) { true to repo.snooze(id = id, until = until) }
    }

    /** The next page, or from the start with [reset]. A failure keeps what is there. */
    suspend fun loadHistory(id: String, limit: Int? = null, reset: Boolean = false) {
        val held = ledger(`for` = id)
        if (held.isLoading || held.isUnsupported) return
        val begun = (if (reset) MeasurementReminderLedger() else held).copy(isLoading = true, error = null)
        ledgers = ledgers + (id to begun)
        try {
            val page = repo.history(id = id, limit = limit, offset = begun.nextOffset.takeIf { it > 0 })
            ledgers = ledgers + (id to begun.copy(events = begun.events + page.events, meta = page.meta, isLoading = false))
        } catch (cancellation: CancellationException) {
            ledgers = ledgers + (id to begun.copy(isLoading = false))
            throw cancellation
        } catch (failure: Exception) {
            val mapped = failure.asHLError()
            val isRefused = isCapabilityRefusal(mapped)
            ledgers = ledgers + (id to begun.copy(isLoading = false, isUnsupported = isRefused, error = mapped.takeIf { !isRefused }))
            if (isRefused) withdraw(MeasurementReminderAction.history, id = id)
        }
    }

    // MARK: - Shared action path

    private suspend fun run(
        action: MeasurementReminderAction,
        id: String,
        call: suspend () -> Pair<Boolean, MeasurementReminderRow>,
    ): MeasurementReminderActionOutcome {
        pendingAction = pendingAction + (id to action)
        try {
            val (applied, canonical) = call()
            reminders = reminders.map { if (it.id == id) canonical else it }
            writeThrough()
            error = null
            // Each of them wrote a line into the history. One that is open is read again.
            if (id in ledgers) loadHistory(id = id, reset = true)
            return if (applied) MeasurementReminderActionOutcome.Applied else MeasurementReminderActionOutcome.NoOp
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            val mapped = failure.asHLError()
            if (isCapabilityRefusal(mapped)) {
                withdraw(action, id = id)
                return MeasurementReminderActionOutcome.Unsupported
            }
            error = mapped
            return MeasurementReminderActionOutcome.Failed(mapped)
        } finally {
            pendingAction = pendingAction - id
        }
    }

    private fun withdraw(action: MeasurementReminderAction, id: String) {
        unsupportedActions = unsupportedActions + (id to unsupportedActions[id].orEmpty() + action)
    }

    private companion object {
        fun isCapabilityRefusal(error: HLError): Boolean = error is HLError.Server && error.refuses(404)
    }
}

enum class MeasurementReminderAction(override val rawValue: String) : RawRepresentable {
    satisfy("satisfy"),
    complete("complete"),
    skip("skip"),
    snooze("snooze"),
    history("history"),
}

sealed interface MeasurementReminderActionOutcome {
    data object Applied : MeasurementReminderActionOutcome

    /** It had been done already. */
    data object NoOp : MeasurementReminderActionOutcome

    /** Not for this reminder. No failure. */
    data object Unsupported : MeasurementReminderActionOutcome
    data class Failed(val error: HLError) : MeasurementReminderActionOutcome

    val succeeded: Boolean
        get() = this == Applied || this == NoOp
}

/** Nobody asked, nothing there, and not for this reminder are three different things. */
data class MeasurementReminderLedger(
    /** The newest first, as the pages came. */
    val events: List<MeasurementReminderEvent> = emptyList(),
    /** Of the last page. */
    val meta: MeasurementReminderHistoryPage.Meta? = null,
    val isLoading: Boolean = false,
    val error: HLError? = null,
    /** The route refused this reminder. */
    val isUnsupported: Boolean = false,
) {
    val isLoaded: Boolean
        get() = meta != null

    val hasMore: Boolean
        get() = meta != null && events.size < meta.total

    val nextOffset: Int
        get() = events.size
}

// inlined: loadDirect, reload: stand in `load` and `changeAndReload`
