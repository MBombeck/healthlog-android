package dev.healthlog.android.screens.medications

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.MedicationPhaseConfig
import dev.healthlog.android.models.MedicationPhaseConfigRefusal
import dev.healthlog.android.models.MedicationReminderPhase
import dev.healthlog.android.repositories.MedicationPhaseConfigProviding
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import kotlinx.coroutines.CancellationException

/**
 * The reminder phases of one medication: the server's value, the draft the sheet
 * edits, and how the read and the save stand. One model for the section and its
 * sheet, so the sentence on the page follows a save at once. "Reset to defaults"
 * only fills the draft; nothing is written before "Save".
 */
class MedicationPhaseConfigModel(val medicationID: String, private val repository: MedicationPhaseConfigProviding) {
    enum class LoadState { idle, loading, loaded, failed }

    var state by mutableStateOf(LoadState.idle)
        private set

    /** What the server holds, its defaults when nothing is stored. */
    var saved: MedicationPhaseConfig? by mutableStateOf(null)
        private set

    /** What the sheet shows and saves. */
    var draft by mutableStateOf(MedicationPhaseConfig.defaults)
        private set

    /** Phases whose field is empty or holds no number. */
    var blankPhases: Set<MedicationReminderPhase> by mutableStateOf(emptySet())
        private set
    var isSaving by mutableStateOf(false)
        private set

    /** One line under the phases after a save that failed. */
    var saveError: String? by mutableStateOf(null)
        private set

    val isDirty: Boolean
        get() = saved.let { it != null && (draft != it || blankPhases.isNotEmpty()) }

    val canSave: Boolean
        get() = state == LoadState.loaded && !isSaving && blankPhases.isEmpty() && draft.phasesOutOfRange.isEmpty()

    /** A failure keeps the sentence of the page and says so in the sheet. */
    suspend fun load() {
        if (state == LoadState.loading) return
        state = LoadState.loading
        try {
            val config = repository.phaseConfig(medicationID)
            saved = config
            draft = config
            blankPhases = emptySet()
            state = LoadState.loaded
        } catch (cancellation: CancellationException) {
            state = LoadState.idle
            throw cancellation
        } catch (_: Exception) {
            state = LoadState.failed
        }
    }

    /** The sheet opens on the server's value, never on a draft left behind. */
    fun beginEditing() {
        saved?.let { draft = it }
        blankPhases = emptySet()
        saveError = null
    }

    fun value(phase: MedicationReminderPhase): Double? = if (phase in blankPhases) null else draft[phase].value.toDouble()

    fun setValue(value: Double?, phase: MedicationReminderPhase) {
        saveError = null
        if (value == null) {
            blankPhases = blankPhases + phase
            return
        }
        blankPhases = blankPhases - phase
        draft = draft.setting(phase, to = draft[phase].copy(value = value.rounded().toInt()))
    }

    fun mode(phase: MedicationReminderPhase): MedicationPhaseConfig.Mode = draft[phase].mode

    fun setMode(mode: MedicationPhaseConfig.Mode, phase: MedicationReminderPhase) {
        saveError = null
        draft = draft.setting(phase, to = draft[phase].copy(mode = mode))
    }

    fun resetToDefaults() {
        draft = MedicationPhaseConfig.defaults
        blankPhases = emptySet()
        saveError = null
    }

    /** `true` when the sheet may close. */
    suspend fun save(): Boolean {
        if (!canSave) return false
        isSaving = true
        try {
            val stored = repository.savePhaseConfig(draft, medicationID)
            saved = stored
            draft = stored
            saveError = null
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (refusal: MedicationPhaseConfigRefusal) {
            saveError = refusal.sentence
        } catch (_: Exception) {
            saveError = localized("med.phases.error.save")
        } finally {
            isSaving = false
        }
        return false
    }
}

// omitted: med_phases_saved: the announcement after a save; TalkBack speaks the page the sheet uncovers, and Android advises against announcing over it
