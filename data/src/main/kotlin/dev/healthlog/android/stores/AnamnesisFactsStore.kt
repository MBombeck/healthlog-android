package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.AnamnesisFactFailure
import dev.healthlog.android.models.AnamnesisFactKind
import dev.healthlog.android.models.AnamnesisFactRevision
import dev.healthlog.android.models.AnamnesisFactState
import dev.healthlog.android.models.AnamnesisFactValue
import dev.healthlog.android.models.AnamnesisFactsPayload
import dev.healthlog.android.repositories.AnamnesisRepository
import kotlinx.coroutines.CancellationException

/** The page of the three answers. It lives as long as the page. */
class AnamnesisFactsStore(private val repo: AnamnesisRepository) {
    var payload: AnamnesisFactsPayload by mutableStateOf(AnamnesisFactsPayload.empty)
        private set
    var isLoading by mutableStateOf(false)
        private set

    /** One read has ended. Before that "never answered" would be a guess. */
    var didLoad by mutableStateOf(false)
        private set
    var loadFailed by mutableStateOf(false)
        private set

    /** The kind that is being written. */
    var pendingKind: AnamnesisFactKind? by mutableStateOf(null)
        private set
    var writeError: String? by mutableStateOf(null)
        private set
    var loadError: String? by mutableStateOf(null)
        private set

    fun state(`for`: AnamnesisFactKind): AnamnesisFactState = payload.state(`for`)

    fun history(`for`: AnamnesisFactKind): List<AnamnesisFactRevision> = payload.history(`for`)

    /** Nothing was ever answered. */
    val isEmpty: Boolean get() = payload.recordedKinds.isEmpty()

    /** Everything that ever held, the newest first. */
    val timeline: List<AnamnesisFactRevision> get() = payload.history.sortedByDescending { it.validFrom }

    suspend fun load() {
        isLoading = true
        loadError = null
        try {
            payload = repo.facts()
            loadFailed = false
            didLoad = true
        } catch (cancellation: CancellationException) {
            // The page was left. iOS notes a failure here; either way "never answered" may not stand there on the way back.
            throw cancellation
        } catch (error: Exception) {
            loadFailed = true
            loadError = AnamnesisFactFailure.from(error).userFacingDescription
            didLoad = true
        } finally {
            isLoading = false
        }
    }

    /** Writes the first answer or corrects the current one, whichever it is. */
    suspend fun setValue(value: AnamnesisFactValue, `for`: AnamnesisFactKind) = write(`for`) {
        val revision = state(`for`).revision
        if (revision != null) repo.correct(revision.id, `for`, to = value) else repo.create(`for`, value)
    }

    /** Closes the current answer. */
    suspend fun removeCurrent(`for`: AnamnesisFactKind) {
        val revision = state(`for`).revision ?: return
        write(`for`) { repo.remove(revision.id) }
    }

    fun clearWriteError() {
        writeError = null
    }

    private suspend fun write(kind: AnamnesisFactKind, request: suspend () -> Unit) {
        if (pendingKind != null) return
        pendingKind = kind
        writeError = null
        try {
            request()
            reload()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            val failure = AnamnesisFactFailure.from(error)
            writeError = failure.userFacingDescription
            if (failure.requiresReload) reload()
        } finally {
            pendingKind = null
        }
    }

    /** After a write. That this read failed is not said a second time, it only marks the answers as old. */
    private suspend fun reload() {
        try {
            payload = repo.facts()
            loadFailed = false
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            loadFailed = true
        }
    }
}
// inlined: handleWriteFailure: write
