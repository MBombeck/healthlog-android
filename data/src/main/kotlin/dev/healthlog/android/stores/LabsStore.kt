package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.labs.BiomarkerCreate
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.BiomarkerMergeRequest
import dev.healthlog.android.models.labs.BiomarkerMergeResult
import dev.healthlog.android.models.labs.BiomarkerPatch
import dev.healthlog.android.models.labs.BiomarkerUnitFactor
import dev.healthlog.android.models.labs.LabOverviewResponse
import dev.healthlog.android.models.labs.LabResultCreate
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.models.labs.LabResultDetailDTO
import dev.healthlog.android.models.labs.LabResultPatch
import dev.healthlog.android.models.labs.LabsListLayout
import dev.healthlog.android.models.labs.LabsRefusal
import dev.healthlog.android.repositories.LabsRepository
import dev.healthlog.android.repositories.isWaitingInQueue
import dev.healthlog.android.repositories.markerHistory
import dev.healthlog.android.repositories.mergeBiomarkers
import dev.healthlog.android.screens.labs.LabsChangesDismissStore
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.services.LogSanitizer
import dev.healthlog.android.services.thresholdnudge.ThresholdNudgeCoordinator
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.StoreEffectDiagnostics
import dev.healthlog.android.util.resultOf
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Lab readings and the catalogue of markers. The server judges a reading; the
 * store only shows what it says. Where the area is switched off, [isDisabled]
 * stands and nothing is an error.
 */
class LabsStore(internal val repository: LabsRepository, private val undo: UndoCoordinator? = null) : LogoutClearable {
    var labs: List<LabResultDTO> by mutableStateOf(emptyList())
        private set
    var biomarkers: List<BiomarkerDTO> by mutableStateOf(emptyList())
        private set

    /** The names the person gave to panels. */
    var customPanels: List<String> by mutableStateOf(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isDisabled by mutableStateOf(false)
        private set
    var lastError: String? by mutableStateOf(null)
        private set

    /** The catalogue failed by itself. The readings are there; this says what is missing beside them. */
    var biomarkerCatalogError: String? by mutableStateOf(null)
        private set
    var total by mutableIntStateOf(0)
        private set

    /** The list by marker is made of this. Null on an older server and before it was read once; then [labs] is grouped. */
    var markerOverview: LabOverviewResponse? by mutableStateOf(null)
        private set
    var listLayout: LabsListLayout? by mutableStateOf(null)
        private set

    /** Says that a reading is out of its range, for whoever asked for that. Null without notifications. */
    // @ObservationIgnored
    var thresholdNudge: ThresholdNudgeCoordinator? = null

    /** Deleted a moment ago and not yet past taking back. */
    var pendingRestoreIDs: List<String> by mutableStateOf(emptyList())
        private set

    /** The rows behind them, so taking one back without a network can show it. */
    private var removedLabs: Map<String, LabResultDTO> = emptyMap()

    /** A merged marker and the one it went into. */
    var mergedMarkerRedirects: Map<String, String> by mutableStateOf(emptyMap())
        internal set

    // @ObservationIgnored
    internal var markerMemo = LabsMarkerMemo()
    private var authenticatedSessionRegistry = AuthenticatedSessionLeaseRegistry()
    private var authenticatedSessionOwnerProvider: () -> String? = { "_anonymous" }
    private var ownsAuthenticatedSessionRegistry = true
    private var isReloading = false

    init {
        authenticatedSessionRegistry.activate(ownerID = "_anonymous")
    }

    fun bindAuthenticatedSessionRegistry(registry: AuthenticatedSessionLeaseRegistry, ownerIDProvider: () -> String?) {
        check(ownsAuthenticatedSessionRegistry) { "authenticated registry already bound" }
        authenticatedSessionRegistry.invalidate()
        authenticatedSessionRegistry = registry
        authenticatedSessionOwnerProvider = ownerIDProvider
        ownsAuthenticatedSessionRegistry = false
    }

    internal fun captureAuthenticatedSessionLease(): AuthenticatedSessionLease? {
        val ownerID = authenticatedSessionOwnerProvider()?.trimmingWhitespacesAndNewlines()?.ifEmpty { null } ?: return null
        return authenticatedSessionRegistry.capture(ownerID = ownerID)
    }

    private fun rotateOwnedAuthenticatedSessionBoundary() {
        if (!ownsAuthenticatedSessionRegistry) return
        authenticatedSessionRegistry.invalidate()
        authenticatedSessionRegistry.activate(ownerID = "_anonymous")
    }

    // MARK: - Load

    /**
     * Four requests, each settled by itself: a catalogue that fails must not
     * take good readings with it. The overview and the layout say nothing when
     * they fail and leave what is there.
     */
    suspend fun load() {
        val sessionLease = captureAuthenticatedSessionLease()
        if (sessionLease == null) {
            StoreEffectDiagnostics.recordRefusal(StoreEffectDiagnostics.Refusal.leaseUnavailable, StoreEffectDiagnostics.Store.labs)
            return
        }
        if (isReloading) return
        isReloading = true
        isLoading = true
        try {
            coroutineScope {
                val labsResult = async { resultOf { repository.labs(limit = historyLimit) } }
                val catalog = async { resultOf { repository.biomarkers() } }
                val overviewResult = async { resultOf { repository.labsOverview() } }
                val layoutResult = async { resultOf { repository.labsListLayout() } }
                val page = labsResult.await()
                val markers = catalog.await()
                val overview = overviewResult.await()
                val layout = layoutResult.await()
                // First of all: the answer of an account that is gone shows nothing, no error either.
                if (!sessionLease.isCurrent()) {
                    StoreEffectDiagnostics.recordRefusal(StoreEffectDiagnostics.Refusal.leaseRetired, StoreEffectDiagnostics.Store.labs)
                    return@coroutineScope
                }
                if (moduleGateClosed(labsFailure = page.exceptionOrNull(), catalogFailure = markers.exceptionOrNull())) return@coroutineScope
                page.onSuccess {
                    labs = it.results
                    total = it.meta?.total ?: it.results.size
                }
                markers.onSuccess {
                    biomarkers = it.biomarkers
                    customPanels = it.customPanels
                }
                // Null is an answer as well: this server has none.
                overview.onSuccess { markerOverview = it }
                layout.onSuccess { listLayout = it }
                publishHalfStatements(
                    anyHalfSucceeded = page.isSuccess || markers.isSuccess,
                    labsFailure = page.exceptionOrNull(),
                    catalogFailure = markers.exceptionOrNull(),
                )
            }
        } finally {
            // Also after a cancellation. Not for a session that is over: the page of the next one may be loading.
            if (sessionLease.ownsRegistryGeneration) {
                isLoading = false
                isReloading = false
            }
        }
    }

    /** Switched off is about the whole area, whichever request said so. */
    private fun moduleGateClosed(labsFailure: Throwable?, catalogFailure: Throwable?): Boolean {
        val disabled = listOfNotNull(labsFailure, catalogFailure).firstOrNull { LabsRepository.isLabsDisabled(it) } ?: return false
        applyError(disabled)
        return true
    }

    private fun publishHalfStatements(anyHalfSucceeded: Boolean, labsFailure: Throwable?, catalogFailure: Throwable?) {
        if (anyHalfSucceeded) isDisabled = false
        lastError = labsFailure?.let { LogSanitizer.redact(it.toString()) }
        lastErrorWasDuplicateName = labsFailure?.let { LabsRepository.isDuplicateName(it) } ?: false
        lastErrorWasMarkerUnitUnset = false
        biomarkerCatalogError = catalogFailure?.let { LogSanitizer.redact(it.toString()) }
    }

    /** Throws, so the page can decide what it shows without the note. */
    suspend fun fetchDetail(id: String): LabResultDetailDTO {
        val sessionLease = captureAuthenticatedSessionLease() ?: throw CancellationException("No session")
        val detail = repository.labDetail(id)
        sessionLease.requireCurrent()
        return detail
    }

    suspend fun reloadBiomarkers() {
        val sessionLease = captureAuthenticatedSessionLease() ?: return
        try {
            val response = repository.biomarkers()
            sessionLease.requireCurrent()
            biomarkers = response.biomarkers
            customPanels = response.customPanels
            clearBiomarkerCatalogStatement()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (sessionLease.isCurrent()) applyError(error)
        }
    }

    // MARK: - Lab-result writes

    /**
     * True also for a reading that waits in the outbox: shown as a failure,
     * somebody would save it a second time under a new key and have it twice.
     * It stands in the list under an id of the app until the next load.
     *
     * A scan that saves twenty rows leaves [reloadAfterCreate] out and loads once.
     */
    suspend fun createLab(body: LabResultCreate, idempotencyKey: IdempotencyKey? = null, reloadAfterCreate: Boolean = true): Boolean {
        val sessionLease = captureAuthenticatedSessionLease() ?: return false
        lastError = null
        val clientEntityId = optimisticID()
        return try {
            val created = repository.createLab(body, idempotencyKey = idempotencyKey, clientEntityId = clientEntityId)
            sessionLease.requireCurrent()
            if (reloadAfterCreate) load()
            sessionLease.requireCurrent()
            // The row as the server stored and judged it.
            thresholdNudge?.handleCreatedLab(created)
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (!sessionLease.isCurrent()) return false
            if (error is HLError && error.shouldPersistToOutbox) {
                labs = listOf(optimisticLab(from = body, id = clientEntityId)) + labs
                total += 1
                lastError = null
                return true
            }
            applyError(error)
            false
        }
    }

    /** A marker that took another unit meanwhile is read again with its readings, so the form can show the value under the new one. */
    suspend fun updateLab(id: String, patch: LabResultPatch): Boolean {
        var unitMoved = false
        val saved = write(
            onQueued = { labs = labs.map { if (it.id == id) it.applying(patch) else it } },
            onFailure = { unitMoved = LabsRefusal.isMarkerUnitMoved(it) },
        ) {
            repository.updateLab(id, patch)
            it.requireCurrent()
            load()
        }
        if (unitMoved) {
            val said = lastError
            load()
            lastError = said
        }
        return saved
    }

    /**
     * One write and what follows it. A refusal is said in [lastError]. One that
     * waits in the outbox is saved: iOS 1.7 tells a failure, and the same change is made again.
     */
    private suspend fun write(onQueued: () -> Unit = {}, onFailure: (Exception) -> Unit = {}, change: suspend (AuthenticatedSessionLease) -> Unit): Boolean {
        val sessionLease = captureAuthenticatedSessionLease() ?: return false
        lastError = null
        return try {
            change(sessionLease)
            sessionLease.requireCurrent()
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (!sessionLease.isCurrent()) return false
            if (error.isWaitingInQueue) {
                onQueued()
                return true
            }
            onFailure(error)
            applyError(error)
            false
        }
    }

    /**
     * Gone at once, with an offer to take it back. [undoMessage] is ready to
     * show. A deletion that waits in the outbox stays done; one the server
     * refuses comes back.
     */
    suspend fun deleteLab(id: String, undoMessage: String) {
        val sessionLease = captureAuthenticatedSessionLease() ?: return
        lastError = null
        val index = labs.indexOfFirst { it.id == id }
        if (index < 0) return
        val removed = labs[index]
        labs = labs.filterIndexed { position, _ -> position != index }
        total = maxOf(0, total - 1)
        pendingRestoreIDs = pendingRestoreIDs + id
        removedLabs = removedLabs + (id to removed)
        undo?.enqueue(message = undoMessage) {
            if (sessionLease.isCurrent()) restore(ids = listOf(id), sessionLease)
        }
        try {
            repository.deleteLab(id)
            sessionLease.requireCurrent()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (!sessionLease.isCurrent()) return
            // It waits: gone for the person, and later for the server.
            if (error.isWaitingInQueue) return
            if (labs.none { it.id == id }) {
                labs = labs.toMutableList().apply { add(minOf(index, size), removed) }.sortedByDescending { it.takenAt }
                total += 1
            }
            pendingRestoreIDs = pendingRestoreIDs.filter { it != id }
            removedLabs = removedLabs - id
            undo?.dismiss(reason = UndoCoordinator.DismissReason.cancelled)
            applyError(error)
        }
    }

    suspend fun restore(ids: List<String>): Boolean {
        val sessionLease = captureAuthenticatedSessionLease() ?: return false
        return restore(ids, sessionLease)
    }

    private suspend fun restore(ids: List<String>, sessionLease: AuthenticatedSessionLease): Boolean {
        if (ids.isEmpty()) return true
        if (!sessionLease.isCurrent()) return false
        lastError = null
        return try {
            repository.restoreLabs(ids)
            sessionLease.requireCurrent()
            pendingRestoreIDs = pendingRestoreIDs.filter { it !in ids }
            removedLabs = removedLabs - ids.toSet()
            load()
            sessionLease.requireCurrent()
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (!sessionLease.isCurrent()) return false
            if (error.isWaitingInQueue) {
                pendingRestoreIDs = pendingRestoreIDs.filter { it !in ids }
                showRestored(ids)
                return true
            }
            applyError(error)
            false
        }
    }

    /** Taken back without a network: the request waits, the row stands again. */
    private fun showRestored(ids: List<String>) {
        val rows = ids.mapNotNull { removedLabs[it] }.filter { row -> labs.none { it.id == row.id } }
        removedLabs = removedLabs - ids.toSet()
        labs = (labs + rows).sortedByDescending { it.takenAt }
        total += rows.size
    }

    // MARK: - Biomarker writes

    /** True also for one that waits, as in [createLab]. */
    suspend fun createBiomarker(body: BiomarkerCreate): Boolean {
        val sessionLease = captureAuthenticatedSessionLease() ?: return false
        lastError = null
        val clientEntityId = optimisticID()
        return try {
            repository.createBiomarker(body, clientEntityId = clientEntityId)
            sessionLease.requireCurrent()
            reloadBiomarkers()
            sessionLease.requireCurrent()
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (!sessionLease.isCurrent()) return false
            if (error is HLError && error.shouldPersistToOutbox) {
                biomarkers = listOf(optimisticBiomarker(from = body, id = clientEntityId)) + biomarkers
                lastError = null
                return true
            }
            applyError(error)
            false
        }
    }

    /** Loads the readings as well: they carry the name, the unit and the range of the marker. */
    suspend fun updateBiomarker(id: String, patch: BiomarkerPatch): Boolean = write(
        onQueued = { biomarkers = biomarkers.map { if (it.id == id) it.applying(patch) else it } },
        onFailure = { noteMergedMarker(it, oldId = id) },
    ) {
        repository.updateBiomarker(id, patch)
        it.requireCurrent()
        load()
    }

    /** The server deletes the marker with all of its readings. */
    suspend fun deleteBiomarker(id: String): Boolean = write(onQueued = { dropMarker(id) }, onFailure = { noteMergedMarker(it, oldId = id) }) {
        repository.deleteBiomarker(id)
        it.requireCurrent()
        load()
    }

    /** While the deletion waits, the readings go with their marker here as they will on the server. */
    private fun dropMarker(id: String) {
        biomarkers = biomarkers.filter { it.id != id }
        val kept = labs.filter { it.biomarkerId != id }
        total = maxOf(0, total - (labs.size - kept.size))
        labs = kept
    }

    var lastErrorWasDuplicateName by mutableStateOf(false)
        private set

    /** Then the sheet offers to set the unit of the marker first. */
    var lastErrorWasMarkerUnitUnset by mutableStateOf(false)
        private set

    internal suspend fun runBiomarkerMerge(into: String, sources: List<String>, dryRun: Boolean): BiomarkerMergeResult? {
        val picked = sources.filter { it != into }.take(BiomarkerMergeRequest.maxSources)
        if (picked.isEmpty()) return null
        val sessionLease = captureAuthenticatedSessionLease() ?: return null
        return try {
            val result = repository.mergeBiomarkers(into, sourceIds = picked, dryRun = dryRun)
            sessionLease.requireCurrent()
            if (!dryRun) recordMerge(into, sources = picked)
            result
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (sessionLease.isCurrent()) applyError(error)
            null
        }
    }

    /** Handed back and not kept. */
    suspend fun fetchHistory(biomarkerId: String?, analyte: String): List<LabResultDTO>? {
        val lease = captureAuthenticatedSessionLease() ?: return null
        val rows = tryOrNull { repository.markerHistory(biomarkerId, analyte) }
        return if (lease.isCurrent()) rows else null
    }

    // MARK: - Logout

    override fun clearOnLogout() {
        rotateOwnedAuthenticatedSessionBoundary()
        LabsChangesDismissStore.setDismissedPanelDate(null)
        labs = emptyList()
        biomarkers = emptyList()
        customPanels = emptyList()
        markerOverview = null
        listLayout = null
        pendingRestoreIDs = emptyList()
        removedLabs = emptyMap()
        total = 0
        isLoading = false
        isReloading = false
        isDisabled = false
        lastError = null
        lastErrorWasDuplicateName = false
        lastErrorWasMarkerUnitUnset = false
        biomarkerCatalogError = null
        mergedMarkerRedirects = emptyMap()
        // iOS keeps the last list until the next one is built.
        markerMemo = LabsMarkerMemo()
    }

    // MARK: - Private

    private fun clearBiomarkerCatalogStatement() {
        biomarkerCatalogError = null
    }

    /** What is shown is a sentence. The error itself goes to the log. */
    private fun applyError(error: Throwable) {
        if (LabsRepository.isLabsDisabled(error)) {
            isDisabled = true
            labs = emptyList()
            biomarkers = emptyList()
            customPanels = emptyList()
            markerOverview = null
            lastError = null
            lastErrorWasDuplicateName = false
            lastErrorWasMarkerUnitUnset = false
            clearBiomarkerCatalogStatement()
            return
        }
        lastErrorWasDuplicateName = LabsRepository.isDuplicateName(error)
        lastErrorWasMarkerUnitUnset = LabsRefusal.isMarkerUnitUnset(error)
        HLLog.ui.error("Labs write failed: ${LogSanitizer.redact((error as? HLError)?.logLabel ?: error.javaClass.simpleName)}")
        lastError = LabsRefusal.sentence(error) ?: HLError.userFacingText(error)
    }

    // MARK: - Further units, read afresh

    /** Applied to what the server holds right now, so a unit added elsewhere meanwhile stays. */
    suspend fun setUnits(edited: List<BiomarkerUnitFactor>, editedFrom: List<BiomarkerUnitFactor>, `for`: String, into: String? = null): Boolean {
        val sessionLease = captureAuthenticatedSessionLease() ?: return false
        val fresh = tryOrNull { repository.biomarker(id = `for`) }?.units
        val units = if (fresh == null) edited else BiomarkerUnitFactor.applying(edited, from = editedFrom, onto = fresh)
        if (!sessionLease.isCurrent()) return false
        return setUnits(units, `for` = `for`, into = into)
    }

    companion object {
        /** As many as the web reads: the page of one marker filters them for its chart. */
        const val historyLimit = 500
    }
}

// omitted: seedForTesting: a test fills the store over the network
