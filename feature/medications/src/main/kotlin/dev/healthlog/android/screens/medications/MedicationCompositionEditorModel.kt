package dev.healthlog.android.screens.medications

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.AICapabilityState
import dev.healthlog.android.models.AIUsageLevel
import dev.healthlog.android.models.AccountAccess
import dev.healthlog.android.models.AccountAccessLevel
import dev.healthlog.android.models.AccountAccessSection
import dev.healthlog.android.models.AccountRecordKind
import dev.healthlog.android.models.MedicationIngredient
import dev.healthlog.android.models.NutrientServerCatalog
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.SupplementLabelProposal
import dev.healthlog.android.models.entryText
import dev.healthlog.android.repositories.MedicationIngredientsRepository
import dev.healthlog.android.repositories.SupplementLabelReadFailure
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import java.text.DecimalFormatSymbols
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job

/**
 * The state and the writes of the composition form. A row names a code of the
 * server's catalogue, an amount and one of the code's units; the server converts
 * and keeps what was entered. A label photo fills the same rows as a proposal,
 * and nothing is stored until the person saves.
 */
class MedicationCompositionEditorModel(
    val medicationID: String,
    lines: List<MedicationIngredient>,
    private val repository: MedicationIngredientsRepository,
    private val offReason: () -> String? = { null },
    private val locale: Locale = Locale.getDefault(),
) {
    sealed interface CatalogState {
        data object Loading : CatalogState
        data class Loaded(val catalog: NutrientServerCatalog) : CatalogState
        data class Disabled(val reason: String?) : CatalogState
        data object Failed : CatalogState
    }

    data class Row(
        val nutrient: String = "",
        val amountText: String = "",
        val unit: String = "",
        /** A proposal the reader was unsure of, or one whose unit the catalogue does not offer. */
        val needsCheck: Boolean = false,
        /** The units the server allows, after it refused this row's unit. */
        val allowedUnits: List<String>? = null,
        val id: UUID = UUID.randomUUID(),
    )

    var catalogState: CatalogState by mutableStateOf(CatalogState.Loading)
        private set
    var rows: List<Row> by mutableStateOf(lines.map { Row(it.nutrient, RecordedNumber.entryText(it.enteredAmount ?: it.amountPerUnit, locale), it.enteredUnit ?: it.unit) })
        private set
    var source by mutableStateOf(MedicationIngredientsRepository.Source.manual)
        private set
    var proposal: SupplementLabelProposal? by mutableStateOf(null)
        private set
    var isSaving by mutableStateOf(false)
        private set
    var isReading by mutableStateOf(false)
        private set
    var saveError: String? by mutableStateOf(null)
        private set
    var labelError: String? by mutableStateOf(null)
        private set
    private val initialBody = rows.mapNotNull { line(it, locale) }
    private var readTask: Job? = null
    private var lastBody: MedicationIngredientsRepository.PutBody? = null
    private var lastKey = IdempotencyKey()

    // MARK: - Catalogue

    val catalog: NutrientServerCatalog?
        get() = (catalogState as? CatalogState.Loaded)?.catalog

    /** Reads the catalogue once; coming back from the camera keeps it. */
    suspend fun loadCatalog() {
        if (catalog != null) return
        catalogState = try {
            CatalogState.Loaded(repository.catalog())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            catalogState(after = error, offReason = offReason()) ?: return
        }
    }

    suspend fun retryCatalog() {
        catalogState = CatalogState.Loading
        loadCatalog()
    }

    // MARK: - Rows

    val canAddRow: Boolean
        get() = rows.size < MedicationIngredientsRepository.maxLines && !isBusy

    fun addRow() {
        if (canAddRow) rows = rows + Row()
    }

    fun remove(id: UUID) {
        rows = rows.filterNot { it.id == id }
    }

    /** Choosing a nutrient sets its canonical unit. */
    fun choose(nutrient: String, `for`: UUID) =
        edit(`for`) { it.copy(nutrient = nutrient, unit = catalog?.entry(nutrient)?.unit ?: "", needsCheck = false, allowedUnits = null) }

    fun setUnit(unit: String, `for`: UUID) = edit(`for`) { it.copy(unit = unit, allowedUnits = null) }

    fun setAmount(text: String, `for`: UUID) = edit(`for`) { it.copy(amountText = text, needsCheck = false) }

    private fun edit(id: UUID, change: (Row) -> Row) {
        rows = rows.map { if (it.id == id) change(it) else it }
    }

    /** The codes other rows use already; one nutrient appears once. */
    fun takenCodes(except: UUID): Set<String> = rows.filter { it.id != except && it.nutrient.isNotEmpty() }.map { it.nutrient }.toSet()

    // MARK: - Save

    val isBusy: Boolean
        get() = isSaving || isReading

    /** Every row names a nutrient, a unit and an amount above zero. */
    val rowsAreValid: Boolean
        get() = rows.all { line(it, locale) != null }

    val hasChanges: Boolean
        get() = source == MedicationIngredientsRepository.Source.labelAI || rows.mapNotNull { line(it, locale) } != initialBody || rows.size != initialBody.size

    val canSave: Boolean
        get() = catalog != null && !isBusy && rowsAreValid && hasChanges

    /** The key stays the same while the body does, so a retry after a lost answer is answered from the first write. */
    suspend fun save(): Boolean {
        if (catalog == null || isBusy) return false
        if (!rowsAreValid) {
            saveError = localized("medications.composition.edit.invalidRow")
            return false
        }
        val body = MedicationIngredientsRepository.PutBody(rows.mapNotNull { line(it, locale) }, source)
        if (body != lastBody) {
            lastBody = body
            lastKey = IdempotencyKey()
        }
        isSaving = true
        saveError = null
        try {
            repository.save(medicationID, body, lastKey)
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            saveError = message(afterSaveError = error)
            return false
        } finally {
            isSaving = false
        }
    }

    private fun message(afterSaveError: Exception): String? {
        val key = when (afterSaveError) {
            is HLError.Canceled -> return null
            is HLError.ModuleDisabled -> "notAllowed"
            is HLError.Offline, is HLError.Network -> "offline"
            is HLError.Server -> when {
                afterSaveError.status == 422 && afterSaveError.code == "medications.ingredients.unitMismatch" -> {
                    markUnitMismatches()
                    "unitMismatch"
                }
                afterSaveError.status == 422 && afterSaveError.code == "medications.ingredients.invalid" -> "invalid"
                afterSaveError.status == 403 -> "notAllowed"
                afterSaveError.status == 404 -> "gone"
                else -> "generic"
            }
            else -> "generic"
        }
        return when (key) {
            "notAllowed" -> localized("medications.composition.edit.error.notAllowed")
            "offline" -> localized("medications.composition.edit.error.offline")
            "unitMismatch" -> localized("medications.composition.edit.error.unitMismatch")
            "invalid" -> localized("medications.composition.edit.error.invalid")
            "gone" -> localized("medications.composition.edit.error.gone")
            else -> localized("medications.composition.edit.error.generic")
        }
    }

    /** The refusal does not name the row, so the rows are held against the catalogue the server takes its units from. */
    fun markUnitMismatches() {
        val catalog = catalog ?: return
        rows = rows.map { row ->
            val offered = catalog.entry(row.nutrient)?.offeredUnits
            if (offered == null || row.unit in offered) row else row.copy(allowedUnits = offered)
        }
    }

    // MARK: - Label photo

    /** Reads one picture into a proposal. [picture] makes the JPEG, off the main thread. */
    fun readLabel(picture: suspend () -> ByteArray) {
        if (isBusy) return
        isReading = true
        labelError = null
        readTask = Task {
            try {
                apply(repository.readLabel(medicationID, picture()))
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                labelError = SupplementLabelReadFailure.of(error)?.sentence
            } finally {
                isReading = false
                readTask = null
            }
        }
    }

    /** A picture that could not be taken or opened on the phone. */
    fun reportLocal(failure: SupplementLabelReadFailure) {
        labelError = failure.sentence
    }

    fun cancelRead() {
        readTask?.cancel()
        readTask = null
        isReading = false
    }

    /** A proposal replaces the rows of the form. What the catalogue does not know, or names twice, is listed as unmatched. */
    fun apply(proposal: SupplementLabelProposal) {
        val unmatched = proposal.unmatched.toMutableList()
        val next = mutableListOf<Row>()
        for (line in proposal.lines) {
            val entry = catalog?.entry(line.nutrient)?.takeIf { it.code != NutrientServerCatalog.notAnIngredient }
            if (entry == null || next.any { it.nutrient == line.nutrient } || next.size >= MedicationIngredientsRepository.maxLines) {
                if (line.printedText.isNotEmpty()) unmatched += line.printedText
                continue
            }
            val offered = line.unit in entry.offeredUnits
            next += Row(line.nutrient, RecordedNumber.entryText(line.amount, locale), if (offered) line.unit else entry.unit, needsCheck = line.isLowConfidence || !offered)
        }
        rows = next
        source = MedicationIngredientsRepository.Source.labelAI
        this.proposal = proposal.copy(unmatched = unmatched)
    }

    companion object {
        /** Null keeps the state. A server without the route cannot edit: it reads as a failed catalogue. */
        fun catalogState(after: Exception, offReason: String?): CatalogState? = when {
            after is HLError.Canceled -> null
            after is HLError.ModuleDisabled || (after is HLError.Server && after.status == 403) -> CatalogState.Disabled(offReason)
            else -> CatalogState.Failed
        }

        /** The line for the server, or null while the row is incomplete. */
        fun line(`for`: Row, locale: Locale): MedicationIngredientsRepository.Line? {
            val amount = parseAmount(`for`.amountText, locale)
            if (`for`.nutrient.isEmpty() || `for`.unit.isEmpty() || amount == null || amount <= 0 || !amount.isFinite()) return null
            return MedicationIngredientsRepository.Line(`for`.nutrient, amount, `for`.unit)
        }

        /** A typed amount: the decimal separator of the language, a comma or a dot, no grouping. */
        fun parseAmount(text: String, locale: Locale): Double? {
            val separator = DecimalFormatSymbols.getInstance(locale).decimalSeparator
            val normalized = text.trim().replace(separator, '.').replace(',', '.')
            if (normalized.isEmpty() || !normalized.all { it in '0'..'9' || it == '.' } || normalized.count { it == '.' } > 1) return null
            return normalized.toDoubleOrNull()
        }
    }
}

/** Who may edit a composition and who may have a label read. */
object MedicationCompositionAccess {
    /** Always on the own record, on a shared one with the right to manage its medications. */
    fun canEdit(access: AccountAccess): Boolean {
        val active = access.active ?: return true
        return active.level == AccountAccessLevel.manage && active.allows(AccountAccessSection.medications, write = true)
    }

    fun isOwnRecord(access: AccountAccess): Boolean = access.active == null && access.recordKind == AccountRecordKind.self

    /** Only on the own record, only when the server says that it can read one, never on the frugal level. */
    fun offersLabelPhoto(access: AccountAccess, reportsCapabilities: Boolean, capability: AICapabilityState, usage: AIUsageLevel?): Boolean =
        isOwnRecord(access) && reportsCapabilities && capability.available && capability.isAvailable && usage != AIUsageLevel.frugal

    /** The categories the composition is offered for before one is stored. */
    fun offersEmptyComposition(category: String?): Boolean = category?.uppercase(Locale.ROOT) in setOf("VITAMIN", "SUPPLEMENT")
}

// omitted: init: the constructor
