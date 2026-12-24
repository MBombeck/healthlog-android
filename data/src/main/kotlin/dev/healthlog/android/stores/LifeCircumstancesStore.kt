package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.AnamnesisFactFailure
import dev.healthlog.android.models.AnamnesisFactRevision
import dev.healthlog.android.models.ModuleAccessState
import dev.healthlog.android.models.lifecircumstances.LifeCircumstances
import dev.healthlog.android.models.lifecircumstances.LifeSectionDraft
import dev.healthlog.android.models.lifecircumstances.LifeSectionKey
import dev.healthlog.android.repositories.LifeCircumstancesRepository
import dev.healthlog.android.repositories.OptimisticConflictCode
import dev.healthlog.android.repositories.isOptimisticConflict
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** The page of the life circumstances. It lives as long as the page. */
class LifeCircumstancesStore(internal val repo: LifeCircumstancesRepository) {
    sealed interface Phase {
        data object Loading : Phase
        data object Loaded : Phase

        /** The first read failed, there is nothing to show. */
        data class Failed(val message: String) : Phase

        /** Off for this person, with the server's reason where there is one. */
        data class Disabled(val reason: String?) : Phase
    }

    var phase: Phase by mutableStateOf(Phase.Loading)
        private set
    var payload: LifeCircumstances? by mutableStateOf(null)
        private set

    /** Reading again failed while older answers stand there. */
    var isStale by mutableStateOf(false)
        private set
    var savingSection: LifeSectionKey? by mutableStateOf(null)
        private set

    /** A switch for the AI or a "still true" is on its way. */
    var isUpdatingSettings by mutableStateOf(false)
        private set
    private val errors = mutableStateMapOf<LifeSectionKey, String>()

    /** Why the last save of a section failed. */
    val sectionErrors: Map<LifeSectionKey, String> get() = errors

    /** One sentence about the page as a whole. */
    var notice: String? by mutableStateOf(null)
        private set

    /** The one word about alcohol from before the questionnaire. */
    var legacyAlcohol: AnamnesisFactRevision? by mutableStateOf(null)
        internal set

    /** The answers as they are edited. Built again only when the server's have changed. */
    val drafts = mutableStateMapOf<LifeSectionKey, LifeSectionDraft>()
    private val draftBase = mutableMapOf<LifeSectionKey, List<String>>()
    private var aiToken: String? = null

    suspend fun load() {
        if (payload == null) phase = Phase.Loading
        try {
            read()
            loadLegacyAlcohol()
            isStale = false
            phase = Phase.Loaded
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            val refusal = refusal(error)
            when {
                refusal != null -> {
                    payload = null
                    phase = refusal
                }
                payload != null -> {
                    isStale = true
                    phase = Phase.Loaded
                }
                else -> phase = Phase.Failed((error as? HLError)?.userFacingDescription ?: localized("life.loadError"))
            }
        }
    }

    /** The answers, and beside them the state of the switches. */
    private suspend fun read() = coroutineScope {
        val token = async { repo.aiSectionsToken() }
        apply(repo.load())
        aiToken = token.await()
    }

    private fun apply(loaded: LifeCircumstances) {
        payload = loaded
        for (section in loaded.sections) {
            val base = section.facts.map { "${it.id}:${it.kind.rawValue}" }
            if (section.key in drafts && draftBase[section.key] == base) continue
            drafts[section.key] = LifeSectionDraft(section)
            draftBase[section.key] = base
        }
    }

    /** Writes the answers of a section. [validFrom] is the day from which the new ones hold. */
    suspend fun save(key: LifeSectionKey, validFrom: Instant? = null, calendar: Calendar = Calendar.current): Boolean {
        val section = payload?.section(key)
        val draft = draft(key)
        if (savingSection != null || section == null || draft == null) return false
        val writes = draft.writes(against = section, validFrom = validFrom?.let { dayString(it, calendar = calendar) })
        if (writes.isEmpty()) return true
        savingSection = key
        errors.remove(key)
        try {
            for (write in writes) repo.apply(write)
            // The form begins again with what the server holds now.
            draftBase.remove(key)
            reload()
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            errors[key] = AnamnesisFactFailure.from(error).userFacingDescription
            // An id that is gone needs a new one, and half a save needs the truth. What was typed stays unless the answers under it changed.
            reload()
            return false
        } finally {
            savingSection = null
        }
    }

    fun draft(key: LifeSectionKey): LifeSectionDraft? = drafts[key] ?: payload?.section(key)?.let { LifeSectionDraft(it) }

    /** Whether a save would send anything. */
    fun hasChanges(key: LifeSectionKey): Boolean {
        val section = payload?.section(key) ?: return false
        return draft(key)?.hasChanges(against = section) == true
    }

    /** One switch for the AI: that of a section, or of shift work. */
    suspend fun setAI(aiSection: String, included: Boolean) = updateSettings(failure = { if (isConflict(it)) "life.ai.conflict" else "life.ai.saveError" }) {
        aiToken = repo.setAISections(mapOf(aiSection to included), baseUpdatedAt = aiToken)
    }

    suspend fun confirm(key: LifeSectionKey) = updateSettings(failure = { "life.review.confirmError" }) { repo.confirm(key) }

    /** After a conflict the page shows what is true now. */
    private suspend fun updateSettings(failure: (Exception) -> String, write: suspend () -> Unit) {
        if (isUpdatingSettings) return
        isUpdatingSettings = true
        notice = null
        try {
            write()
            reload()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            notice = localized(failure(error))
            if (isConflict(error)) reload()
        } finally {
            isUpdatingSettings = false
        }
    }

    fun clearNotice() {
        notice = null
    }

    /** After a write. The page stays, and a failure marks it as old. */
    private suspend fun reload() {
        try {
            read()
            isStale = false
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            val refusal = refusal(error)
            if (refusal != null) {
                payload = null
                phase = refusal
            } else {
                isStale = true
            }
        }
    }

    companion object {
        /** The record or the module is not this person's to see. */
        internal fun refusal(`for`: Exception): Phase? = when {
            `for` is HLError.ModuleDisabled -> Phase.Disabled(null)
            `for` is HLError.Server && `for`.status == 403 -> Phase.Disabled(ModuleAccessState.notGranted.offReason)
            else -> null
        }

        private fun isConflict(error: Exception): Boolean = error is HLError && error.isOptimisticConflict(OptimisticConflictCode.aboutMe)

        internal fun dayString(date: Instant, calendar: Calendar): String = calendar.day(date).toString()
    }
}
// inlined: handleLoadFailure: load
