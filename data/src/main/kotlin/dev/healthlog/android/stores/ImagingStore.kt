package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.imaging.ImagingExam
import dev.healthlog.android.models.imaging.ImagingExamCreate
import dev.healthlog.android.models.imaging.ImagingExamPatch
import dev.healthlog.android.repositories.ImagingRepository
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

/** The imaging exams. A write goes to the server, and the list follows its answer. */
class ImagingStore(private val repository: ImagingRepository) : LogoutClearable {
    var exams: List<ImagingExam> by mutableStateOf(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var hasLoaded by mutableStateOf(false)
        private set
    var lastError: String? by mutableStateOf(null)
        private set

    /** An answer for the record that was left must not land in the next one. */
    private var generation = 0

    /** Read one by one: an exam the list does not hold stands on its page from this. */
    private var opened: Map<String, ImagingExam> by mutableStateOf(emptyMap())

    fun exam(id: String): ImagingExam? = exams.firstOrNull { it.id == id } ?: opened[id]

    // MARK: - Read

    suspend fun load() {
        if (isLoading) return
        val started = generation
        isLoading = true
        try {
            val fetched = repository.list()
            if (started != generation) return
            exams = sorted(fetched)
            hasLoaded = true
            lastError = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started == generation) note(error, fallback = "imaging.loadError")
        } finally {
            if (started == generation) isLoading = false
        }
    }

    /**
     * One exam again. One that is gone leaves the list. The list takes it only
     * once it was read itself: one row alone would pass for the whole of it.
     */
    suspend fun refresh(id: String): RecordRefreshResult {
        val started = generation
        return try {
            val fresh = repository.exam(id)
            if (started != generation) return RecordRefreshResult.failed
            keep(fresh)
            lastError = null
            RecordRefreshResult.read
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return RecordRefreshResult.failed
            if (ImagingRepository.isNotFound(error)) {
                remove(id)
                return RecordRefreshResult.gone
            }
            note(error)
            RecordRefreshResult.failed
        }
    }

    // MARK: - Writes

    /** The sheet keeps the [attempt], so a second try writes nothing twice. */
    suspend fun create(body: ImagingExamCreate, attempt: CreateAttempt<ImagingExamCreate>): ImagingExam? = write(land = ::upsert) {
        attempt.send(body) { wanted, key -> repository.create(wanted, idempotencyKey = key) }
    }

    /** Nothing changed is no request. */
    suspend fun update(exam: ImagingExam, patch: ImagingExamPatch): ImagingExam? {
        if (patch.isEmpty) return exam
        return write(onFailure = { if (ImagingRepository.isNotFound(it)) remove(exam.id) }, land = ::keep) {
            repository.update(id = exam.id, patch)
        }
    }

    private suspend fun write(onFailure: (Exception) -> Unit = {}, land: (ImagingExam) -> Unit, send: suspend () -> ImagingExam): ImagingExam? {
        val started = generation
        lastError = null
        return try {
            val written = send()
            if (started != generation) return null
            land(written)
            written
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started == generation) {
                onFailure(error)
                note(error)
            }
            null
        }
    }

    /** The files stay in the vault. One that is gone already counts as deleted. */
    suspend fun delete(exam: ImagingExam): Boolean {
        val started = generation
        lastError = null
        try {
            repository.delete(id = exam.id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return false
            if (!ImagingRepository.isNotFound(error)) {
                note(error, fallback = "imaging.deleteFailed")
                return false
            }
        }
        if (started != generation) return false
        remove(exam.id)
        return true
    }

    fun clearError() {
        lastError = null
    }

    override fun clearOnLogout() {
        generation += 1
        exams = emptyList()
        opened = emptyMap()
        isLoading = false
        hasLoaded = false
        lastError = null
    }

    private fun upsert(exam: ImagingExam) {
        exams = sorted(exams.filter { it.id != exam.id } + exam)
    }

    private fun keep(exam: ImagingExam) {
        opened = opened + (exam.id to exam)
        if (hasLoaded) upsert(exam)
    }

    private fun remove(id: String) {
        exams = exams.filter { it.id != id }
        opened = opened - id
    }

    private fun note(error: Exception, fallback: String? = null) {
        HLLog.ui.error("Imaging request failed: ${(error as? HLError)?.logLabel ?: error.javaClass.simpleName}")
        lastError = ImagingErrorWording.sentence(`for` = error, fallback = fallback)
    }

    companion object {
        /** The newest first, and those of one day by their id as the server does. */
        internal fun sorted(exams: List<ImagingExam>): List<ImagingExam> =
            exams.sortedWith(compareByDescending<ImagingExam> { it.dayKey.orEmpty() }.thenByDescending { it.id })
    }
}

object ImagingErrorWording {
    /** [fallback] is the key of what could not be done, for a failure of the server that says nothing more. */
    fun sentence(`for`: Throwable, fallback: String? = null): String = when {
        ImagingRepository.isNotFound(`for`) -> localized("imaging.notFound")
        ImagingRepository.isInvalid(`for`) -> localized("imaging.saveFailed")
        fallback == "imaging.loadError" && `for` is HLError.Server -> localized("imaging.loadError")
        fallback == "imaging.deleteFailed" && `for` is HLError.Server -> localized("imaging.deleteFailed")
        else -> HLError.userFacingText(`for`)
    }
}

// omitted: seedForTesting: a test fills the store over the network
