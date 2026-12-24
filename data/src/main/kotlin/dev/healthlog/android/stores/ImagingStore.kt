package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.imaging.ImagingExam
import dev.healthlog.android.models.imaging.ImagingExamCreate
import dev.healthlog.android.models.imaging.ImagingExamPatch
import dev.healthlog.android.repositories.ImagingRepository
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

    fun exam(id: String): ImagingExam? = exams.firstOrNull { it.id == id }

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

    /** One exam again. One that is gone leaves the list. */
    suspend fun refresh(id: String) {
        val started = generation
        try {
            val fresh = repository.exam(id)
            if (started == generation) upsert(fresh)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return
            if (ImagingRepository.isNotFound(error)) exams = exams.filter { it.id != id } else note(error)
        }
    }

    // MARK: - Writes

    /** The sheet keeps the key until this works, so a second try writes nothing twice. */
    suspend fun create(body: ImagingExamCreate, idempotencyKey: IdempotencyKey): ImagingExam? = write {
        repository.create(body, idempotencyKey = idempotencyKey)
    }

    /** Nothing changed is no request. */
    suspend fun update(exam: ImagingExam, patch: ImagingExamPatch): ImagingExam? {
        if (patch.isEmpty) return exam
        return write(onFailure = { if (ImagingRepository.isNotFound(it)) exams = exams.filter { row -> row.id != exam.id } }) {
            repository.update(id = exam.id, patch)
        }
    }

    private suspend fun write(onFailure: (Exception) -> Unit = {}, send: suspend () -> ImagingExam): ImagingExam? {
        val started = generation
        lastError = null
        return try {
            val written = send()
            if (started != generation) return null
            upsert(written)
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
        exams = exams.filter { it.id != exam.id }
        return true
    }

    fun clearError() {
        lastError = null
    }

    override fun clearOnLogout() {
        generation += 1
        exams = emptyList()
        isLoading = false
        hasLoaded = false
        lastError = null
    }

    private fun upsert(exam: ImagingExam) {
        exams = sorted(exams.filter { it.id != exam.id } + exam)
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
