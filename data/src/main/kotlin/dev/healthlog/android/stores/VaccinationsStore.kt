package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.CustomVaccineWrite
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccinationBoosterPlan
import dev.healthlog.android.models.VaccinationCreate
import dev.healthlog.android.models.VaccinationDetail
import dev.healthlog.android.models.VaccinationLotExpiry
import dev.healthlog.android.models.VaccinationPatch
import dev.healthlog.android.models.VaccinationRenewal
import dev.healthlog.android.models.imaging.ImagingExamDocument
import dev.healthlog.android.repositories.VaccinationsRepository
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.services.RecordFiling
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.isAtLeast
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.localizedStandardCompare
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** The doses. A write shows at once and goes back when the server refuses. */
class VaccinationsStore(private val repository: VaccinationsRepository, private val undo: UndoCoordinator? = null) : LogoutClearable {
    /** The newest first. */
    var vaccinations: List<Vaccination> by mutableStateOf(emptyList())
        private set

    /** The boosters already planned, null when the grant does not show them. */
    var renewals: List<VaccinationRenewal>? by mutableStateOf(null)
        private set

    /** By vaccine, or by date. Null from a server without the choice: then they stand by date. */
    var isByVaccine: Boolean? by mutableStateOf(null)
        private set

    /** The documents filed against a dose, by its id; a dose without an entry is one whose documents are not known. */
    var documents: Map<String, List<ImagingExamDocument>> by mutableStateOf(emptyMap())
        private set

    /** The record's own vaccines, read when the sheet opens. */
    var customVaccines: List<Vaccination.CustomVaccineRef> by mutableStateOf(emptyList())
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

    /** The doses read one by one or written here. A dose the list does not have (yet) stands on its page from this. */
    private var opened: Map<String, Vaccination> by mutableStateOf(emptyMap())

    /** Counts the sign-outs: an answer of the last account changes nothing. */
    private var generation = 0

    val isEmpty: Boolean get() = vaccinations.isEmpty()

    fun vaccination(id: String): Vaccination? = vaccinations.firstOrNull { it.id == id } ?: opened[id]

    fun lotExpiryWriteKey(serverVersion: String? = UserDefaults.standard.string(forKey = KnownServerVersion.defaultsKey)): String? =
        VaccinationLotExpiry.writeKey(observed = vaccinations, serverVersion = serverVersion)

    suspend fun load(forceRevalidate: Boolean = false) {
        if (isLoading) return
        val started = generation
        isLoading = true
        try {
            val (fetched, layout) = coroutineScope {
                val layout = async { readLayout(forceRevalidate) }
                repository.list(forceRevalidate = forceRevalidate) to layout.await()
            }
            if (started != generation) return
            isByVaccine = layout
            vaccinations = sorted(fetched.vaccinations)
            renewals = fetched.renewals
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

    /** One that cannot be read leaves the list as it stands, at first as the server lays it out by default. */
    private suspend fun readLayout(forceRevalidate: Boolean): Boolean? =
        if (!offersGrouping) null else tryOrNull { repository.layout(forceRevalidate) }?.isByVaccine ?: isByVaccine ?: true

    private val offersGrouping: Boolean get() = ServerFeatureKeys.isOpen(ServerFeatureKey.vaccinationsGroupBy)

    /** The page follows at once, and a failure puts the old choice back. */
    suspend fun group(byVaccine: Boolean) {
        val before = isByVaccine
        if (before == null || before == byVaccine) return
        val started = generation
        isByVaccine = byVaccine
        lastError = null
        try {
            repository.saveLayout(byVaccine)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return
            isByVaccine = before
            lastError = HLError.userFacingText(error)
        }
    }

    /** Reads one dose with its documents; the list leaves those out. A failure leaves what is known: the page then shows none and a change does not touch them. */
    suspend fun refresh(id: String): RecordRefreshResult {
        val started = generation
        try {
            val detail = repository.detail(id = id)
            if (started != generation) return RecordRefreshResult.failed
            adopt(detail)
            upsert(detail.dose)
            return RecordRefreshResult.read
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation || !VaccinationsRepository.isDoseNotFound(error)) return RecordRefreshResult.failed
            remove(id)
            return RecordRefreshResult.gone
        }
    }

    /** Reads the own vaccines; a server without them, or a failed read, keeps the last list. */
    suspend fun loadCustomVaccines() {
        val started = generation
        val fetched = tryOrNull { repository.customVaccines() }
        if (fetched != null && started == generation) customVaccines = fetched
    }

    // MARK: - Writes

    /** [preview] stands in the list until the server has answered. What the server filed. [CreateAttempt.filed] tells whether that was [body] or an earlier try whose answer was lost. */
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
            adopt(updated)
            upsert(updated.dose)
            refreshRenewals()
            updated.dose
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
        val before = vaccinations to opened
        remove(dose.id)
        try {
            repository.delete(dose.id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return false
            if (!VaccinationsRepository.isDoseNotFound(error)) {
                vaccinations = before.first
                opened = before.second
                note(error, fallback = "vaccinations.deleteFailed")
                return false
            }
            return true
        }
        if (started != generation) return false
        undo?.enqueue(message = localized("vaccinations.deleted")) { restore(dose, generation = started) }
        refreshRenewals()
        return true
    }

    /** The undo of a deletion: the same dose, with its documents. */
    private suspend fun restore(dose: Vaccination, generation: Int) {
        if (generation != this.generation) return
        lastError = null
        try {
            val restored = repository.restore(id = dose.id)
            if (generation != this.generation) return
            adopt(restored)
            upsert(restored.dose)
            refreshRenewals()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (generation == this.generation) note(error, fallback = "vaccinations.restoreFailed")
        }
    }

    // MARK: - Booster

    /** Plans the reminder the form asked for. The dose is saved already, so a failure says that and what to do. */
    suspend fun planBooster(`for`: Vaccination, plan: VaccinationBoosterPlan): Boolean {
        val started = generation
        return try {
            repository.planBooster(id = `for`.id, plan = plan)
            if (started != generation) return false
            load(forceRevalidate = true)
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return false
            HLLog.ui.error("Vaccination booster failed: $error")
            lastError = localized("vaccinations.booster.failed")
            false
        }
    }

    /** A changed, deleted or restored dose may move a planned booster on the server; with none planned there is nothing to read again. */
    private suspend fun refreshRenewals() {
        if (!renewals.isNullOrEmpty()) load(forceRevalidate = true)
    }

    // MARK: - Own vaccines

    /** Adds one (without an [id]) or changes one. Null when it is saved, else what the form says. */
    suspend fun saveCustomVaccine(id: String?, body: CustomVaccineWrite, filing: RecordFiling<CustomVaccineWrite, Vaccination.CustomVaccineRef>): String? {
        val started = generation
        var failure: Exception? = null
        suspend fun attempted(write: suspend () -> Vaccination.CustomVaccineRef): Vaccination.CustomVaccineRef? = try {
            write()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            failure = error
            null
        }
        suspend fun change(id: String) = attempted { repository.saveCustomVaccine(id = id, body = body, idempotencyKey = IdempotencyKey()) }
        return try {
            val saved = (
                if (id != null) {
                    change(id)
                } else {
                    filing.save(body, create = { sent, attempt -> attempted { attempt.send(sent, ::add) } }, amend = { change(it.id) })
                }
                ) ?: throw failure ?: HLError.Unknown("")
            if (started != generation) return ""
            customVaccines = (customVaccines.filter { it.id != saved.id } + saved).sortedWith { one, other -> localizedStandardCompare(one.name, other.name) }
            if (id != null) load(forceRevalidate = true)
            null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            customError(error, fallback = "vaccinations.custom.saveFailed")
        }
    }

    /**
     * This route remembers no answer by key, it only refuses a second vaccine of
     * a name. One the list did not know and that says exactly this is the one an
     * earlier try filed. Any other is a refusal, so the next name is not held up
     * by this one.
     */
    private suspend fun add(body: CustomVaccineWrite, key: IdempotencyKey): Vaccination.CustomVaccineRef {
        val known = customVaccines.map { it.id }.toSet()
        try {
            return repository.saveCustomVaccine(id = null, body = body, idempotencyKey = key)
        } catch (error: HLError.Server) {
            if (error.status != 409) throw error
            return repository.customVaccines().firstOrNull { it.id !in known && body.describes(it) } ?: throw HLError.Server(422, error.code, error.message)
        }
    }

    /** Removes one; its doses keep the name. Null when it is gone. */
    suspend fun deleteCustomVaccine(vaccine: Vaccination.CustomVaccineRef): String? {
        val started = generation
        try {
            repository.deleteCustomVaccine(id = vaccine.id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if ((error as? HLError.Server)?.refuses(404) != true) return customError(error, fallback = "vaccinations.custom.deleteFailed")
        }
        if (started != generation) return null
        customVaccines = customVaccines.filter { it.id != vaccine.id }
        load(forceRevalidate = true)
        return null
    }

    private fun customError(error: Exception, fallback: String): String {
        HLLog.ui.error("Own vaccine write failed: $error")
        return VaccinationErrorWording.sentence(error, fallback = fallback)
    }

    fun clearError() {
        lastError = null
    }

    override fun clearOnLogout() {
        generation += 1
        vaccinations = emptyList()
        renewals = null
        isByVaccine = null
        documents = emptyMap()
        opened = emptyMap()
        customVaccines = emptyList()
        isLoading = false
        hasLoaded = false
        lastError = null
        isRouteMissing = false
    }

    private fun remove(id: String) {
        vaccinations = vaccinations.filter { it.id != id }
        opened = opened - id
    }

    /** Keeps the documents an answer carries. */
    private fun adopt(detail: VaccinationDetail) {
        detail.documents?.let { documents = documents + (detail.dose.id to it) }
    }

    /** The dose as it is now. The list takes it only once it has been read; one row alone would pass for the whole of it. */
    private fun upsert(dose: Vaccination) {
        opened = opened + (dose.id to dose)
        if (!hasLoaded) return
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
            if (`for`.code == "vaccination.custom.name-taken") return localized("vaccinations.custom.nameTaken")
            if (`for`.code == "vaccination.identity-required") return localized("vaccinations.form.identityHint")
            if (VaccinationsRepository.isDoseNotFound(`for`)) return localized("vaccinations.notFound")
            if (`for`.refuses(404, 422, 409)) return localized(fallback)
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
