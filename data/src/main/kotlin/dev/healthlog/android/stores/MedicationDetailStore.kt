package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.ComplianceDisplay
import dev.healthlog.android.models.ComplianceWindowResult
import dev.healthlog.android.models.Glp1DetailsDTO
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationCompliancePayload
import dev.healthlog.android.models.MedicationDoseHistoryEnvelope
import dev.healthlog.android.models.MedicationInventoryItemDTO
import dev.healthlog.android.models.MedicationInventoryListDTO
import dev.healthlog.android.models.MedicationSupplySummary
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.models.PaginatedIntakeMeta
import dev.healthlog.android.repositories.MedicationTherapyLogRepository
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.compliance
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.tryOrNull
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

    /** Everything at once. What the page can do without fails without a word. */
    suspend fun load() {
        isLoading = true
        error = null
        hasSettledIntakeCollection = false
        val medication = medication
        try {
            supervisorScope {
                val details = async { repo.glp1Details(medicationID = medication.id) }
                val intakes = async { repo.intakeHistory(medicationID = medication.id, limit = intakesPageSize, offset = 0) }
                val compliance = async { repo.compliance(medicationID = medication.id) }
                val doseHistory = async { repo.doseHistory(medicationID = medication.id) }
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
                drainRemainingIntakes()
                hasSettledIntakeCollection = true
                this@MedicationDetailStore.compliance = tryOrNull { compliance.await() }
                this@MedicationDetailStore.doseHistory = tryOrNull { doseHistory.await() }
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
            appendPage(repo.intakeHistory(medicationID = medication.id, limit = intakesPageSize, offset = intakes.size).let { it.events to it.meta })
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            isLoading = false
        }
    }

    private fun appendPage(page: Pair<List<PaginatedIntakeEvent>, PaginatedIntakeMeta>) {
        intakes = intakes + page.first
        intakesMeta = page.second
        hasMoreIntakes = page.first.size == intakesPageSize
    }

    /** The history is shown whole. A failure half way leaves what came. */
    private suspend fun drainRemainingIntakes() {
        var pages = 0
        while (hasMoreIntakes && pages < maxDrainPages) {
            pages += 1
            val total = intakesMeta?.total
            val page = if (total != null && intakes.size >= total) {
                null
            } else {
                tryOrNull { repo.intakeHistory(medicationID = medication.id, limit = intakesPageSize, offset = intakes.size) }
            }
            if (page == null || page.events.isEmpty()) {
                hasMoreIntakes = false
                return
            }
            appendPage(page.events to page.meta)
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
        hasSettledComplianceLoad = false
        hasSettledIntakeCollection = false
        isLoading = false
        error = null
    }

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

        /** 2400 doses. A wrong total must not go on for ever. */
        private const val maxDrainPages = 80
    }
}

// omitted: efficacy, reloadEfficacy, setEfficacyTarget: the effect of a medication, with its own package
// omitted: drugLevelSection, pkGeneration, onDrugLevelCurveComputed, drug, isGLP1Recognised, isUnknownGLP1Brand: the drug level, with its own package
// omitted: registerContainer, updateContainer, deleteContainer: the supply editor, with its own package
// omitted: _testInject: tests go through the server
