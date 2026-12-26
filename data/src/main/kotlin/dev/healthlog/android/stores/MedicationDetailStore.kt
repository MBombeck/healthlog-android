package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.ComplianceDisplay
import dev.healthlog.android.models.ComplianceWindowResult
import dev.healthlog.android.models.EfficacyTargetSelection
import dev.healthlog.android.models.Glp1DetailsDTO
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationCompliancePayload
import dev.healthlog.android.models.MedicationDoseHistoryEnvelope
import dev.healthlog.android.models.MedicationEfficacyDTO
import dev.healthlog.android.models.MedicationInventoryCreate
import dev.healthlog.android.models.MedicationInventoryItemDTO
import dev.healthlog.android.models.MedicationInventoryListDTO
import dev.healthlog.android.models.MedicationInventoryPatch
import dev.healthlog.android.models.MedicationSupplySummary
import dev.healthlog.android.models.PaginatedIntakeEnvelope
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.models.PaginatedIntakeMeta
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog
import dev.healthlog.android.pharmacokinetics.Glp1PK
import dev.healthlog.android.repositories.MedicationTherapyLogRepository
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.compliance
import dev.healthlog.android.repositories.efficacy
import dev.healthlog.android.repositories.setEfficacyTarget
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope

/** The page of one medication. It lives as long as the page. */
class MedicationDetailStore(
    medication: Medication,
    private val repo: MedicationsRepository,
    /** Null: no supply is shown. */
    private val therapyRepo: MedicationTherapyLogRepository? = null,
    private val profileTimeZoneProvider: () -> ZoneId = { HLClock.zone() },
) : LogoutClearable {
    /** Changes when the form saved it. */
    var medication: Medication by mutableStateOf(medication)
        private set
    var details: Glp1DetailsDTO? by mutableStateOf(null)
        private set
    var intakes: List<PaginatedIntakeEvent> by mutableStateOf(emptyList())
        internal set

    /** Every change of the person moves it on. */
    internal var intakesGeneration = 0L
    var intakesMeta: PaginatedIntakeMeta? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var hasMoreIntakes by mutableStateOf(false)
        private set
    var compliance: MedicationCompliancePayload? by mutableStateOf(null)
        private set

    /** Every planned dose and what became of it, from which the server counts its percentage. */
    var doseHistory: MedicationDoseHistoryEnvelope? by mutableStateOf(null)
        private set

    /** Until then the figure is a placeholder and not "unknown". */
    var hasSettledComplianceLoad by mutableStateOf(false)
        private set
    var hasSettledIntakeCollection by mutableStateOf(false)
        private set

    /** What came of it, as the server sees it. Null without the route. */
    var efficacy: MedicationEfficacyDTO? by mutableStateOf(null)
        private set

    /** How the level of a GLP-1 medication went. Nothing until the history is complete, or it would grow under the reader's eyes. */
    var drugLevelSection: DrugLevelSection by mutableStateOf(DrugLevelSection.Loading)
        internal set

    /** What was worked out for an older load is thrown away. */
    internal var pkGeneration = 0
        private set

    /** Null for a name the catalogue does not know. Nobody then falls back to the curve of another. */
    val drug: GLP1DrugCatalog.DrugRecord? =
        GLP1DrugCatalog.detectDrugID(fromMedicationName = medication.name)?.let { GLP1DrugCatalog.drug(`for` = it) }
    var inventoryItems: List<MedicationInventoryItemDTO>? by mutableStateOf(null)
        private set
    var inventorySummary: MedicationSupplySummary? by mutableStateOf(null)
        private set
    val hasGenericInventory: Boolean
        get() = !inventoryItems.isNullOrEmpty()

    internal val profileTimeZone: ZoneId
        get() = profileTimeZoneProvider()
    internal val profileCalendar: Calendar
        get() = Calendar(profileTimeZone)

    val isGLP1Recognised: Boolean
        get() = medication.treatmentClass == "GLP1" && drug != null

    /** A GLP-1 medication whose name says nothing to the catalogue. */
    val isUnknownGLP1Brand: Boolean
        get() = medication.treatmentClass == "GLP1" && drug == null

    /** Everything at once. What the page can do without fails without a word. */
    suspend fun load() {
        isLoading = true
        error = null
        pkGeneration += 1
        hasSettledIntakeCollection = false
        drugLevelSection = DrugLevelSection.Loading
        val medication = medication
        try {
            supervisorScope {
                val details = async { repo.glp1Details(medicationID = medication.id) }
                val intakes = async { repo.intakeHistory(medicationID = medication.id, limit = intakesPageSize, offset = 0) }
                val compliance = async { repo.compliance(medicationID = medication.id) }
                val doseHistory = async { repo.doseHistory(medicationID = medication.id) }
                val efficacy = async { repo.efficacy(medicationID = medication.id) }
                val inventory = async { fetchInventory() }
                // Asked for every medication, meaningful for one class.
                this@MedicationDetailStore.details = if (medication.treatmentClass == "GLP1") {
                    details.await()
                } else {
                    tryOrNull { details.await() }
                    null
                }
                val intakesPage = intakes.await()
                show(intakesPage.events, intakesPage.meta)
                this@MedicationDetailStore.doseHistory = tryOrNull { doseHistory.await() }
                if (needsWholeHistory(medication, hasLedger = this@MedicationDetailStore.doseHistory != null)) drainRemainingIntakes()
                hasSettledIntakeCollection = true
                recomputeDrugLevelSection()
                this@MedicationDetailStore.compliance = tryOrNull { compliance.await() }
                this@MedicationDetailStore.efficacy = efficacy.await()
                val inventoryList = inventory.await()
                inventoryItems = inventoryList?.items
                inventorySummary = inventoryList?.summary
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            // On every way out, or the page waits for ever.
            hasSettledComplianceLoad = true
            hasSettledIntakeCollection = true
            settleDrugLevelSectionIfStillLoading()
            isLoading = false
        }
    }

    private fun show(events: List<PaginatedIntakeEvent>, meta: PaginatedIntakeMeta) {
        intakes = events
        intakesMeta = meta
        hasMoreIntakes = events.size == intakesPageSize
    }

    private suspend fun fetchInventory(): MedicationInventoryListDTO? =
        tryOrNull { therapyRepo?.inventoryList(medicationID = medication.id) }

    /** After every dose: the server takes it from the stock. */
    suspend fun reloadInventory() {
        val refreshed = fetchInventory() ?: return
        inventoryItems = refreshed.items
        inventorySummary = refreshed.summary
    }

    // Each waits in the outbox when it has to, and tells the caller that it failed. The stock is read again either way.

    suspend fun registerContainer(body: MedicationInventoryCreate) = changeInventory { it.createInventoryItem(medicationID = medication.id, body = body) }

    suspend fun updateContainer(itemID: String, patch: MedicationInventoryPatch) =
        changeInventory { it.updateInventoryItem(medicationID = medication.id, itemID = itemID, patch = patch) }

    suspend fun deleteContainer(itemID: String) = changeInventory { it.deleteInventoryItem(medicationID = medication.id, itemID = itemID) }

    private suspend fun changeInventory(write: suspend (MedicationTherapyLogRepository) -> Unit) {
        val therapyRepo = therapyRepo ?: return
        try {
            write(therapyRepo)
        } finally {
            Task { reloadInventory() }
        }
    }

    /** After every correction: the server decides which slot a dose belongs to. */
    suspend fun reloadDoseHistory() {
        tryOrNull { repo.doseHistory(medicationID = medication.id) }?.let { doseHistory = it }
    }

    /**
     * After a mark and after a refusal: the row may have another id now, and a
     * server without the dose history shows nothing but these. As much as is
     * shown is read, in one piece. Dropped when the person changed a row
     * meanwhile: it is older than that, and the change reads again.
     */
    suspend fun reloadIntakes() {
        val generation = intakesGeneration
        val shown = intakes.size
        var rows = emptyList<PaginatedIntakeEvent>()
        do {
            val page = tryOrNull { repo.intakeHistory(medicationID = medication.id, limit = reloadPageSize, offset = rows.size) } ?: return
            rows = rows + page.events
            val isLast = page.events.size < reloadPageSize
            if (isLast || rows.size >= shown) {
                if (generation != intakesGeneration) return
                intakes = rows
                intakesMeta = page.meta
                hasMoreIntakes = !isLast
            }
        } while (!isLast && rows.size < shown)
    }

    /** Only the same medication, edited. */
    fun updateMedication(updated: Medication) {
        if (updated.id == medication.id) medication = updated
    }

    suspend fun loadMoreIntakes() {
        if (!hasMoreIntakes || isLoading) return
        isLoading = true
        try {
            appendPage(repo.intakeHistory(medicationID = medication.id, limit = intakesPageSize, offset = intakes.size), limit = intakesPageSize)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            isLoading = false
        }
    }

    private fun appendPage(page: PaginatedIntakeEnvelope, limit: Int) {
        intakes = intakes + page.events
        intakesMeta = page.meta
        hasMoreIntakes = page.events.size == limit
    }

    /**
     * All of it, for what [needsWholeHistory]. In larger pages than iOS, which
     * asks for thirty at a time. A failure half way leaves what came.
     */
    private suspend fun drainRemainingIntakes() {
        var pages = 0
        while (hasMoreIntakes && pages < maxDrainPages) {
            pages += 1
            val total = intakesMeta?.total
            val page = if (total != null && intakes.size >= total) {
                null
            } else {
                tryOrNull { repo.intakeHistory(medicationID = medication.id, limit = reloadPageSize, offset = intakes.size) }
            }
            if (page == null || page.events.isEmpty()) {
                hasMoreIntakes = false
                return
            }
            appendPage(page, limit = reloadPageSize)
        }
    }

    /** iOS lets the store go with its page. Here a page may still be on its way out. */
    override fun clearOnLogout() {
        details = null
        intakes = emptyList()
        intakesMeta = null
        hasMoreIntakes = false
        compliance = null
        doseHistory = null
        inventoryItems = null
        inventorySummary = null
        efficacy = null
        drugLevelSection = DrugLevelSection.Loading
        pkGeneration += 1
        hasSettledComplianceLoad = false
        hasSettledIntakeCollection = false
        isLoading = false
        error = null
    }

    /** Holds the medication against something else, or lets go of it, and reads again what holds now. */
    suspend fun setEfficacyTarget(selection: EfficacyTargetSelection) {
        try {
            repo.setEfficacyTarget(medicationID = medication.id, selection = selection)
            efficacy = repo.efficacy(medicationID = medication.id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        }
    }

    // MARK: - Types that Swift declares in `MedicationDetailStore+PK.swift`

    sealed interface DrugLevelSection {
        /** The history still comes in. The page keeps the room free. */
        data object Loading : DrugLevelSection
        data object Empty : DrugLevelSection
        data class Curve(val curve: DrugLevelCurve) : DrugLevelSection
    }

    data class DrugLevelCurve(
        val doses: List<Glp1PK.DoseEvent>,
        val samples: List<Glp1PK.Sample>,
        /** One for each sample, for what is said aloud. */
        val phases: List<Glp1PK.ShotPhase>,
        /** So the curve does not move under the reader's eyes. */
        val asOf: Instant,
    )

    // MARK: - Types that Swift declares in `MedicationDetailStore+Compliance.swift`

    /** The figure of the page, the server's and never counted here. */
    data class ServerAdherence(
        val rate: Int,
        val taken: Int,
        /** Taken and missed. */
        val expected: Int,
        /** Null from an older server, then 30. */
        val windowDays: Int? = null,
        val missed: Int? = null,
    ) {
        constructor(window: ComplianceWindowResult) : this(rate = window.rate, taken = window.taken, expected = window.taken + window.missed)

        constructor(display: ComplianceDisplay) : this(
            rate = display.long.rate,
            taken = display.long.taken ?: 0,
            expected = (display.long.expected ?: 0.0).rounded().toInt(),
            windowDays = display.longDays,
            missed = display.long.missed,
        )
    }

    /** One day of the row of circles. */
    enum class VerlaufGlyph { onTime, late, missed, noSchedule }

    sealed interface ComplianceKPIState {
        data object Pending : ComplianceKPIState
        data class Server(val adherence: ServerAdherence) : ComplianceKPIState
        data object NotApplicable : ComplianceKPIState

        /** Kept as a record. */
        data object NotTracked : ComplianceKPIState
        data object Unavailable : ComplianceKPIState
    }

    companion object {
        private const val intakesPageSize = 30

        /** The most the server answers at once is 500. */
        private const val reloadPageSize = 200

        /** 6000 doses. A wrong total must not go on for ever. */
        private const val maxDrainPages = 30

        /**
         * Whether the page needs every intake on opening. With the server's ledger
         * the history, the track and the numbers come from it. An injection still
         * needs them: the level of the drug adds up its doses, and the body map its
         * sites. Without a ledger (an older server) they are the history.
         */
        fun needsWholeHistory(of: Medication, hasLedger: Boolean): Boolean = !hasLedger || of.isInjection || of.injectionSiteCaptureEnabled
    }
}

// inlined: reloadEfficacy: setEfficacyTarget
// omitted: onDrugLevelCurveComputed: a test looks at the section
// inlined: pkGenerationCounter: `pkGeneration`
// omitted: _testInject: tests go through the server
