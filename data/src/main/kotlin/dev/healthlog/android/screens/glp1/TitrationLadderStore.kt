package dev.healthlog.android.screens.glp1

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.Glp1DoseChangeDTO
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog
import dev.healthlog.android.repositories.Glp1DoseChangePatch
import dev.healthlog.android.repositories.Glp1DoseChangeRepository
import dev.healthlog.android.repositories.MedicationsRepository.PatchField
import dev.healthlog.android.stores.LogoutClearable
import dev.healthlog.android.stores.asHLError
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.resultOf
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job

/**
 * The steps of a dose: those of the server, and those of this phone that wait
 * to be sent. Each of them goes up once, under its own id, and is marked then.
 * Of two on one day the one of the phone stands, because it was entered last.
 */
class TitrationLadderStore(val medicationID: String, val catalogDrug: GLP1DrugCatalog.DrugRecord?, private val repo: GLP1LocalRepository) :
    LogoutClearable {
    /** With those that were sent. */
    var localSteps: List<TitrationStepEntrySnapshot> by mutableStateOf(emptyList())
        private set
    var serverChanges: List<Glp1DoseChangeDTO> by mutableStateOf(emptyList())
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    private val server: Glp1DoseChangeRepository?
        get() = repo.doseChangeServer
    private var isUploading = false

    /** Deleted while they may have been on their way. One that lands after all is deleted again. */
    private val deletedWhileUploading = mutableSetOf<String>()
    private var uploadTask: Job? = null

    val canEditServerSteps: Boolean
        get() = server != null

    // MARK: - Load + mutate

    suspend fun load(serverChanges: List<Glp1DoseChangeDTO>) {
        this.serverChanges = serverChanges
        isLoading = true
        error = null
        try {
            localSteps = repo.titrationSteps(medicationID = medicationID)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
            return
        } finally {
            isLoading = false
        }
        startUpload()
    }

    /** Without a word: a step that does not get there stays and is sent with the next load. */
    suspend fun uploadPending() {
        val server = server
        if (server == null || isUploading) return
        isUploading = true
        try {
            val pending = Glp1DoseChangeUploadPlan.pending(localSteps)
            if (pending.isEmpty()) return
            pending.forEach { upload(it, server) }
            tryOrNull { repo.titrationSteps(medicationID = medicationID) }?.let { localSteps = it }
        } finally {
            isUploading = false
        }
    }

    private suspend fun upload(step: TitrationStepEntrySnapshot, server: Glp1DoseChangeRepository) {
        val held = Glp1DoseChangeUploadPlan.serverStep(holding = step, `in` = serverChanges)
        val resolution = if (held != null) {
            Glp1DoseChangeUploadPlan.Resolution.MarkUploaded(serverID = held)
        } else {
            val result = resultOf { server.create(medicationID = medicationID, step = Glp1DoseChangeUploadPlan.body(`for` = step)) }
            val stored = result.getOrNull()
            if (stored != null && deletedWhileUploading.remove(step.id)) {
                tryOrNull { server.deleteByClientId(medicationID = medicationID, clientId = step.id) }
                return
            }
            stored?.let(::adopt)
            Glp1DoseChangeUploadPlan.resolve(result)
        }
        tryOrNull {
            when (resolution) {
                is Glp1DoseChangeUploadPlan.Resolution.MarkUploaded -> repo.markTitrationStepUploaded(localID = step.id, serverID = resolution.serverID)
                is Glp1DoseChangeUploadPlan.Resolution.DropLocal -> repo.deleteTitrationStep(id = step.id)
                is Glp1DoseChangeUploadPlan.Resolution.KeepPending -> Unit
            }
        }
    }

    /** Null once it is on the phone, else what went wrong. It is sent right after. */
    suspend fun add(effectiveFrom: Instant, doseMg: Double, note: String?): HLError? {
        try {
            val inserted = repo.addTitrationStep(medicationID = medicationID, effectiveFrom = effectiveFrom, doseMg = doseMg, note = note)
            localSteps = (localSteps + inserted).sortedBy { it.effectiveFrom }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            return failure.asHLError()
        }
        startUpload()
        return null
    }

    /** The sheet does not wait for it: without a connection that could take long. */
    private fun startUpload() {
        if (server == null) return
        val previous = uploadTask
        uploadTask = Task {
            previous?.join()
            uploadPending()
        }
    }

    /** For tests. */
    internal suspend fun settleUpload() {
        uploadTask?.join()
    }

    /** One the server has is corrected there. */
    suspend fun update(id: String, effectiveFrom: Instant, dose: Double, note: String?): HLError? {
        val server = server
        try {
            val stored = serverChanges.firstOrNull { it.id == id }
            if (server != null && stored != null) {
                // Dose and unit go together, and only once changed: a new note must not rewrite a dose the server keeps in µg.
                val step = TitrationLadderEntry(stored)
                val doseChanged = dose != step.dose
                val patch = Glp1DoseChangePatch(
                    effectiveFrom = effectiveFrom,
                    doseValue = if (doseChanged) maxOf(0.0, minOf(dose, Glp1DoseChangeUploadPlan.maxDose)) else null,
                    doseUnit = if (doseChanged) step.otherUnit ?: "mg" else null,
                    // Every field is sent, and an emptied note clears it.
                    note = note?.let { PatchField.Value(it.prefixCharacters(Glp1DoseChangeUploadPlan.maxNoteLength)) } ?: PatchField.Null,
                )
                adopt(server.update(medicationID = medicationID, doseChangeID = id, patch = patch))
                return null
            }
            repo.updateTitrationStep(id = id, effectiveFrom = effectiveFrom, doseMg = dose, note = note)
            localSteps = repo.titrationSteps(medicationID = medicationID)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            return failure.asHLError()
        }
        startUpload()
        return null
    }

    suspend fun delete(id: String): Boolean {
        error = null
        val server = server
        return try {
            if (server != null && serverChanges.any { it.id == id }) {
                server.delete(medicationID = medicationID, doseChangeID = id)
                serverChanges = serverChanges.filter { it.id != id }
                tryOrNull { repo.deleteTitrationSteps(serverID = id) }
                localSteps = localSteps.filter { it.serverID != id }
            } else {
                val waitingUpload = localSteps.any { it.id == id && it.serverID == null }
                repo.deleteTitrationStep(id = id)
                localSteps = localSteps.filter { it.id != id }
                if (waitingUpload && server != null) {
                    if (isUploading) deletedWhileUploading += id
                    // The server never takes this id again, so one that is on its way is refused.
                    tryOrNull { server.deleteByClientId(medicationID = medicationID, clientId = id) }
                }
            }
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
            false
        }
    }

    private fun adopt(stored: Glp1DoseChangeDTO) {
        serverChanges = if (serverChanges.any { it.id == stored.id }) {
            serverChanges.map { if (it.id == stored.id) stored else it }
        } else {
            serverChanges + stored
        }
    }

    // MARK: - Derived data

    /** The oldest first. */
    val mergedTimeline: List<TitrationLadderEntry>
        get() {
            val calendar = Calendar(HLClock.zone())
            val localByDay = localSteps.filter { it.serverID == null }.groupBy { calendar.startOfDay(it.effectiveFrom) }
            val local = localByDay.values.map { rows -> TitrationLadderEntry(rows.maxBy { it.createdAt }) }
            val server = serverChanges.filter { calendar.startOfDay(it.effectiveFrom) !in localByDay }.map { TitrationLadderEntry(it) }
            return (local + server).sortedBy { it.effectiveFrom }
        }

    val currentStep: TitrationLadderEntry?
        get() = mergedTimeline.lastOrNull()

    /** The schedule of the label, up to the dose that was recorded. */
    val catalogTimelineSteps: List<TitrationCatalogTimeline.Step>
        get() = catalogDrug?.let { TitrationCatalogTimeline.resolve(ladderMg = it.titrationStepsMg, currentDoseMg = currentStep?.let { step -> step.dose.takeIf { step.otherUnit == null } }) }.orEmpty()

    override fun clearOnLogout() {
        uploadTask?.cancel()
        uploadTask = null
        localSteps = emptyList()
        serverChanges = emptyList()
        error = null
        isLoading = false
        isUploading = false
        deletedWhileUploading.clear()
    }
}

data class TitrationLadderEntry(
    val id: String,
    val effectiveFrom: Instant,
    /** In milligrams, or in [otherUnit]. */
    val dose: Double,
    val note: String?,
    val source: Source,
    /** The unit of a step that is not in milligrams or micrograms, entered on the web. */
    val otherUnit: String? = null,
) {
    enum class Source { local, server }

    constructor(local: TitrationStepEntrySnapshot) : this(local.id, local.effectiveFrom, local.doseMg, local.note, Source.local)

    constructor(server: Glp1DoseChangeDTO) : this(
        server.id, server.effectiveFrom, server.doseValue / if (server.isMicrograms) 1000 else 1, server.note, Source.server,
        otherUnit = server.doseUnit.takeUnless { server.isMicrograms || it.trim().lowercase() in setOf("", "mg") },
    )
}

private val Glp1DoseChangeDTO.isMicrograms: Boolean
    get() = doseUnit.trim().lowercase() in setOf("mcg", "\u00B5g", "\u03BCg", "ug")
// inlined: mergeSorted: stands in `add`
