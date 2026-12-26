package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.records.FamilyHistoryCreate
import dev.healthlog.android.models.records.FamilyHistoryEntryDTO
import dev.healthlog.android.models.records.FamilyHistoryPatch
import dev.healthlog.android.repositories.FamilyHistoryRepository
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.makeProvisionalEntityID
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.iso8601
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The conditions in the family. */
class FamilyHistoryStore(private val repository: FamilyHistoryRepository, private val undo: UndoCoordinator? = null) : LogoutClearable {
    var records: List<FamilyHistoryEntryDTO> by mutableStateOf(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var lastError: String? by mutableStateOf(null)
        private set
    private var isReloading = false
    private val pendingDeletes = mutableMapOf<String, Job>()

    suspend fun load() {
        if (isReloading) return
        isReloading = true
        isLoading = true
        try {
            val fetched = repository.list()
            // A row that is on its way out does not come back for these five seconds.
            records = if (pendingDeletes.isEmpty()) fetched else fetched.filter { it.id !in pendingDeletes }
            lastError = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            applyError(error)
        } finally {
            isLoading = false
            isReloading = false
        }
    }

    suspend fun create(body: FamilyHistoryCreate): FamilyHistoryEntryDTO? {
        lastError = null
        val clientEntityId = OutboxQueue.makeProvisionalEntityID()
        return try {
            val created = repository.create(body, clientEntityId = clientEntityId)
            load()
            created
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (error is HLError && error.shouldPersistToOutbox) {
                val optimistic = optimisticEntry(body, clientEntityId)
                records = listOf(optimistic) + records
                lastError = null
                optimistic
            } else {
                applyError(error)
                null
            }
        }
    }

    suspend fun update(id: String, patch: FamilyHistoryPatch): Boolean {
        lastError = null
        return try {
            repository.update(id, patch)
            load()
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (error is HLError && error.shouldPersistToOutbox) {
                lastError = null
                true
            } else {
                applyError(error)
                false
            }
        }
    }

    /**
     * The row goes at once and the deletion into the queue, the request only when
     * nobody took it back. iOS 1.7 keeps the deletion in memory for those seconds:
     * the record is back when the app is closed meanwhile.
     */
    fun delete(record: FamilyHistoryEntryDTO, undoMessage: String) {
        val index = records.indexOfFirst { it.id == record.id }
        if (index < 0) return
        records = records.filterIndexed { at, _ -> at != index }
        lastError = null
        pendingDeletes[record.id]?.cancel()
        // As long as "Undo" stands, which is longer for somebody who needs more time to read it.
        val window = undo?.enqueue(message = undoMessage, ttl = deleteUndoWindow) { cancelPendingDelete(record, originalIndex = index) }?.ttl ?: deleteUndoWindow
        pendingDeletes[record.id] = Task { commitDelete(record, originalIndex = index, window) }
    }

    private fun cancelPendingDelete(record: FamilyHistoryEntryDTO, originalIndex: Int) {
        pendingDeletes.remove(record.id)?.cancel()
        putBack(record, originalIndex)
    }

    private suspend fun commitDelete(record: FamilyHistoryEntryDTO, originalIndex: Int, window: Double) {
        try {
            repository.delete(record.id) {
                // The queue has a thread of its own, the list of a page does not.
                withContext(Dispatchers.Main) {
                    delay(window.seconds)
                    pendingDeletes.remove(record.id)
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (error is HLError && error.shouldPersistToOutbox || FamilyHistoryRepository.isNotFound(error)) return
            putBack(record, originalIndex)
            applyError(error)
        }
    }

    private fun putBack(record: FamilyHistoryEntryDTO, originalIndex: Int) {
        if (records.any { it.id == record.id }) return
        records = records.toMutableList().apply { add(minOf(originalIndex, size), record) }
    }

    override fun clearOnLogout() {
        pendingDeletes.values.forEach { it.cancel() }
        pendingDeletes.clear()
        records = emptyList()
        isLoading = false
        isReloading = false
        lastError = null
    }

    private fun optimisticEntry(from: FamilyHistoryCreate, id: String): FamilyHistoryEntryDTO {
        val now = iso8601(HLClock.now())
        return FamilyHistoryEntryDTO(
            id = id,
            relationship = from.relationship,
            condition = from.condition,
            ageAtOnset = from.ageAtOnset,
            note = from.note,
            createdAt = now,
            updatedAt = now,
        )
    }

    /** iOS shows the description of the error here; the words for a person are the better half of it. */
    private fun applyError(error: Exception) {
        HLLog.ui.error("Family history write failed: $error")
        lastError = HLError.userFacingText(error)
    }

    companion object {
        /** Seconds. */
        const val deleteUndoWindow = 5.0
    }
}
// omitted: seedForTesting: the tests answer the request
