package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.SymptomDefinition
import dev.healthlog.android.models.SymptomDefinitionCreate
import dev.healthlog.android.models.SymptomDefinitionPatch
import dev.healthlog.android.models.SymptomOrder
import dev.healthlog.android.repositories.SymptomEventsRepository
import dev.healthlog.android.screens.illness.SymptomEventSheet
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

/**
 * The person's list of symptoms while it is managed. Made by its page and gone
 * with it. Every write is followed by a fresh read, so the list always shows
 * what the server holds, a half-done reorder included.
 */
class SymptomDefinitionsStore(private val repository: SymptomEventsRepository, private val offReason: () -> String? = { null }) {
    sealed interface State {
        data object Loading : State
        data object Loaded : State
        data class Disabled(val reason: String?) : State
        data object Failed : State
    }

    var state: State by mutableStateOf(State.Loading)
        private set
    var definitions: List<SymptomDefinition> by mutableStateOf(emptyList())
        private set
    var isMutating by mutableStateOf(false)
        private set

    /** The sentence of the last refused write. */
    var mutationError: String? by mutableStateOf(null)
        private set

    /** The symptoms offered for logging, in the person's order. */
    val shown: List<SymptomDefinition>
        get() = definitions.filter { it.isActive }

    val hidden: List<SymptomDefinition>
        get() = definitions.filter { !it.isActive }

    suspend fun load() {
        try {
            definitions = repository.definitions()
            state = State.Loaded
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            when {
                error is HLError.Canceled -> Unit
                error is HLError.ModuleDisabled || error is HLError.Server && error.status == 403 -> state = State.Disabled(offReason())
                // A failed read after a write keeps the list on screen.
                state != State.Loaded -> state = State.Failed
            }
        }
    }

    /** What the sheet says, null once it is saved. */
    suspend fun create(label: String, icon: String): String? =
        mutate { repository.createDefinition(SymptomDefinitionCreate(label = label, icon = icon)) }

    suspend fun update(definition: SymptomDefinition, label: String, icon: String): String? {
        val patch = SymptomDefinitionPatch.between(definition, label = label, icon = icon)
        if (patch.isEmpty) return null
        return mutate { repository.updateDefinition(id = definition.id, patch = patch) }
    }

    suspend fun setShown(definition: SymptomDefinition, isActive: Boolean) {
        mutationError = mutate { repository.updateDefinition(id = definition.id, patch = SymptomDefinitionPatch(isActive = isActive)) }
    }

    /** Removes the symptom with everything logged under it. */
    suspend fun delete(definition: SymptomDefinition) {
        mutationError = mutate { repository.deleteDefinition(id = definition.id) }
    }

    suspend fun move(definition: SymptomDefinition, by: Int) {
        val changes = SymptomOrder.changes(shown, moving = definition.id, by = by)
        if (changes.isEmpty()) return
        mutationError = mutate {
            for (change in changes) repository.updateDefinition(id = change.id, patch = SymptomDefinitionPatch(sortOrder = change.sortOrder))
        }
    }

    private suspend fun mutate(work: suspend () -> Unit): String? {
        if (isMutating) return localized("illness.save.failed")
        isMutating = true
        mutationError = null
        try {
            val sentence = try {
                work()
                null
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                sentence(error)
            }
            load()
            return sentence
        } finally {
            isMutating = false
        }
    }

    companion object {
        /** What a refused write says. */
        fun sentence(`for`: Exception): String? =
            if (SymptomEventsRepository.isDefinitionLimit(`for`)) localized("symptoms.manage.limitReached") else SymptomEventSheet.message(`for`)
    }
}
