package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.documents.DeletedDocument
import dev.healthlog.android.repositories.DocumentTrashRefusal
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.repositories.ListCapMeta
import dev.healthlog.android.repositories.deletedDocuments
import dev.healthlog.android.repositories.purge
import dev.healthlog.android.repositories.trashRefusal
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

/**
 * Deleted a short while ago: to be brought back, or removed for good. Works
 * under the session of the vault, and a change here loads the vault again.
 * Belongs to its page and goes with it.
 */
class DocumentsTrashStore(private val vault: DocumentsStore) : LogoutClearable {
    enum class Phase {
        loading,
        loaded,
        failed,

        /** The area is switched off. */
        moduleOff,

        /** Not here: the record is somebody else's. */
        notOffered,
    }

    var phase by mutableStateOf(Phase.loading)
        private set
    var rows: List<DeletedDocument> by mutableStateOf(emptyList())
        private set
    var graceDays: Int? by mutableStateOf(null)
        private set
    var cap: ListCapMeta? by mutableStateOf(null)
        private set
    var busyIDs: Set<String> by mutableStateOf(emptySet())
        private set

    /** The one row that asks whether it may go for good. */
    var confirmingPurgeID: String? by mutableStateOf(null)

    /** Why the last write did not go through. */
    var outcome: String? by mutableStateOf(null)
        private set
    private var generation = 0L

    private val repository: DocumentsRepository
        get() = vault.repository

    val isTruncated: Boolean
        get() = cap?.truncated == true

    suspend fun load() {
        val lease = vault.captureAuthenticatedSessionLease() ?: return
        generation += 1
        val mine = generation
        if (rows.isEmpty()) phase = Phase.loading
        try {
            val page = repository.deletedDocuments()
            if (!lease.isCurrent() || mine != generation) return
            rows = page.data.documents
            graceDays = page.data.graceDays
            cap = page.cap
            phase = Phase.loaded
            if (rows.none { it.id == confirmingPurgeID }) confirmingPurgeID = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (lease.isCurrent() && mine == generation) phase = phase(`for` = error)
        }
    }

    /** Through the vault, so the document is in its list again. */
    suspend fun restore(row: DeletedDocument): Boolean = write(row, purging = false) {
        vault.restore(id = row.id)
    }

    suspend fun purge(row: DeletedDocument): Boolean = write(row, purging = true) {
        repository.purge(id = row.id)
    }

    private suspend fun write(row: DeletedDocument, purging: Boolean, send: suspend () -> Unit): Boolean {
        if (row.id in busyIDs) return false
        val lease = vault.captureAuthenticatedSessionLease() ?: return false
        busyIDs = busyIDs + row.id
        outcome = null
        try {
            send()
            if (!lease.isCurrent()) return false
            if (purging) confirmingPurgeID = null
            rows = rows.filter { it.id != row.id }
            if (purging) vault.refreshUsage()
            load()
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (!lease.isCurrent()) return false
            if (purging) confirmingPurgeID = null
            refuse(error, purging = purging)
            return false
        } finally {
            busyIDs = busyIDs - row.id
        }
    }

    fun acknowledgeOutcome() {
        outcome = null
    }

    /** A row that moved on elsewhere is loaded away. */
    private suspend fun refuse(error: Throwable, purging: Boolean) {
        val refusal = DocumentsRepository.trashRefusal(error, purging = purging)
        outcome = message(`for` = refusal, purging = purging, error = error)
        when (refusal) {
            DocumentTrashRefusal.notDeleted -> {
                vault.load()
                load()
            }
            DocumentTrashRefusal.gone, DocumentTrashRefusal.notFound -> {
                // To be gone is what was asked for.
                if (purging) outcome = null
                vault.refreshUsage()
                load()
            }
            DocumentTrashRefusal.duplicateExists, null -> Unit
        }
    }

    override fun clearOnLogout() {
        generation += 1
        phase = Phase.loading
        rows = emptyList()
        graceDays = null
        cap = null
        busyIDs = emptySet()
        confirmingPurgeID = null
        outcome = null
    }

    companion object {
        internal fun phase(`for`: Throwable): Phase = when {
            DocumentsRepository.isModuleDisabled(`for`) -> Phase.moduleOff
            (`for` as? HLError.Server)?.refuses(403) == true -> Phase.notOffered
            else -> Phase.failed
        }

        internal fun message(`for`: DocumentTrashRefusal?, purging: Boolean, error: Throwable): String = when (`for`) {
            DocumentTrashRefusal.duplicateExists -> localized("documents.trash.restoreDuplicate")
            DocumentTrashRefusal.gone, DocumentTrashRefusal.notFound -> localized("documents.error.purged")
            DocumentTrashRefusal.notDeleted -> localized("documents.trash.notDeleted")
            null -> when {
                error == HLError.Offline -> HLError.Offline.userFacingDescription
                purging -> localized("documents.trash.purgeFailed")
                else -> localized("documents.toast.restoreFailed")
            }
        }
    }
}
