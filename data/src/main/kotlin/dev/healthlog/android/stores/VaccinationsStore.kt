package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccinationCreate
import dev.healthlog.android.models.VaccinationLotExpiry
import dev.healthlog.android.models.VaccinationPatch
import dev.healthlog.android.repositories.VaccinationsRepository
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.isAtLeast
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

/** The doses. A write shows at once and goes back when the server refuses. */
class VaccinationsStore(private val repository: VaccinationsRepository) : LogoutClearable {
    /** The newest first. */
    var vaccinations: List<Vaccination> by mutableStateOf(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var hasLoaded by mutableStateOf(false)
        private set
    var lastError: String? by mutableStateOf(null)
        private set

    /** The server has no doses to give, so the area is not offered. */
    var isRouteMissing by mutableStateOf(false)
        private set

    /** Counts the sign-outs: an answer of the last account changes nothing. */
    private var generation = 0

    val isEmpty: Boolean get() = vaccinations.isEmpty()

    /** For the reads of the form. */
    val repositoryForSheet: VaccinationsRepository get() = repository

    fun vaccination(id: String): Vaccination? = vaccinations.firstOrNull { it.id == id }

    fun lotExpiryWriteKey(serverVersion: String? = UserDefaults.standard.string(forKey = KnownServerVersion.defaultsKey)): String? =
        VaccinationLotExpiry.writeKey(observed = vaccinations, serverVersion = serverVersion)

    suspend fun load(forceRevalidate: Boolean = false) {
        if (isLoading) return
        val started = generation
        isLoading = true
        try {
            val fetched = repository.list(forceRevalidate = forceRevalidate)
            if (started != generation) return
            vaccinations = sorted(fetched)
            hasLoaded = true
            isRouteMissing = false
            lastError = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return
            if (VaccinationsRepository.isRouteMissing(error)) {
                vaccinations = emptyList()
                isRouteMissing = true
                hasLoaded = true
                lastError = null
                return
            }
            HLLog.ui.error("Vaccinations request failed: $error")
            lastError = HLError.userFacingText(error)
        } finally {
            if (started == generation) isLoading = false
        }
    }

    /** [preview] stands in the list until the server has answered. */
    /** What the server filed. [CreateAttempt.filed] tells whether that was [body] or an earlier try whose answer was lost. */
    suspend fun create(body: VaccinationCreate, preview: Vaccination, attempt: CreateAttempt<VaccinationCreate>): Vaccination? {
        val started = generation
        lastError = null
        upsert(preview)
        return try {
            val created = attempt.send(body) { sent, key -> repository.create(sent, idempotencyKey = key) }
            if (started != generation) return null
            remove(preview.id)
            upsert(created)
            created
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return null
            remove(preview.id)
            note(error, fallback = "vaccinations.saveFailed")
            null
        }
    }

    suspend fun update(dose: Vaccination, patch: VaccinationPatch, preview: Vaccination): Vaccination? {
        if (patch.isEmpty) return dose
        val started = generation
        lastError = null
        upsert(preview)
        return try {
            val updated = repository.update(dose.id, patch)
            if (started != generation) return null
            upsert(updated)
            updated
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return null
            if (VaccinationsRepository.isDoseNotFound(error)) remove(dose.id) else upsert(dose)
            note(error, fallback = "vaccinations.saveFailed")
            null
        }
    }

    /** After the question. The row goes at once and comes back when the server refuses. One that is gone already is deleted. */
    suspend fun delete(dose: Vaccination): Boolean {
        val started = generation
        lastError = null
        val before = vaccinations
        remove(dose.id)
        try {
            repository.delete(dose.id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return false
            if (!VaccinationsRepository.isDoseNotFound(error)) {
                vaccinations = before
                note(error, fallback = "vaccinations.deleteFailed")
                return false
            }
        }
        return started == generation
    }

    fun clearError() {
        lastError = null
    }

    override fun clearOnLogout() {
        generation += 1
        vaccinations = emptyList()
        isLoading = false
        hasLoaded = false
        lastError = null
        isRouteMissing = false
    }

    private fun remove(id: String) {
        vaccinations = vaccinations.filter { it.id != id }
    }

    private fun upsert(dose: Vaccination) {
        vaccinations = sorted(vaccinations.filter { it.id != dose.id } + dose)
    }

    private fun note(error: Exception, fallback: String) {
        HLLog.ui.error("Vaccination write failed: $error")
        lastError = VaccinationErrorWording.sentence(error, fallback = fallback)
    }

    companion object {
        /** The newest day first, one day by the id, as the server does. */
        fun sorted(doses: List<Vaccination>): List<Vaccination> =
            doses.distinctBy { it.id }.sortedWith(compareByDescending<Vaccination> { it.dayKey ?: "" }.thenByDescending { it.id })
    }
}

/** What a write that failed says. */
object VaccinationErrorWording {
    /** [fallback] is a key of the texts. */
    fun sentence(`for`: Exception, fallback: String): String {
        if (`for` is HLError.Server) {
            if (`for`.code == "vaccination.identity-required") return localized("vaccinations.form.identityHint")
            if (VaccinationsRepository.isDoseNotFound(`for`)) return localized("vaccinations.notFound")
            if (`for`.status == 404 || `for`.status == 422 || `for`.status == 409) return localized(fallback)
        }
        return HLError.userFacingText(`for`)
    }
}

/** Whether the area is offered at all. */
object VaccinationsAvailability {
    const val minimumServerVersion = "1.38.0"

    fun isAvailable(moduleEnabled: Boolean, serverVersion: String?, routeMissing: Boolean): Boolean {
        if (!moduleEnabled || routeMissing) return false
        return serverVersion == null || ServerVersionInfo(serverVersion).isAtLeast(minimumServerVersion)
    }
}
// omitted: writesAllowed: the demonstration that ships inside the iPhone app; this app has none
// omitted: seedForTesting: the tests answer the requests
