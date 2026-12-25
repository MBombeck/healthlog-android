package dev.healthlog.android.screens.illness

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.models.illness.IllnessEpisodePatch
import dev.healthlog.android.models.illness.IllnessLifecycle
import dev.healthlog.android.stores.IllnessStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces

class EditEpisodeSheetState(private val episode: IllnessEpisodeDTO) : EpisodeFormState(
    label = episode.label,
    type = episode.type,
    lifecycle = episode.lifecycle,
    onsetAt = iso8601WithFractional(episode.onsetAt) ?: HLClock.now(),
    resolvedAt = episode.resolvedAt?.let(::iso8601WithFractional),
    parentConditionId = episode.parentConditionId,
    note = episode.note ?: "",
) {
    override val isStored get() = true

    /** A stored course this app does not know stays a choice as it is; unchanged, it is not sent. */
    val lifecycles: List<IllnessLifecycle> =
        IllnessLifecycle.allCases + listOfNotNull(episode.lifecycle.takeIf { it == IllnessLifecycle.unknown })

    /** True when the sheet may close. Of the plain fields only what changed is sent. */
    suspend fun save(store: IllnessStore, onSaved: ((IllnessEpisodeDTO) -> Unit)?): Boolean {
        saveError = null
        val trimmedLabel = label.trimmingWhitespaces()
        val patch = IllnessEpisodePatch(
            label = trimmedLabel.takeIf { it != episode.label },
            type = type.takeIf { it != episode.type },
            lifecycle = lifecycle.takeIf { it != episode.lifecycle },
            onsetAt = if (onsetAt == iso8601WithFractional(episode.onsetAt)) null else iso8601(onsetAt),
            resolvedAt = if (hasResolvedAt) iso8601(resolvedAt) else null,
            parentConditionId = lifecycle.parentForPatch(chosen = parentConditionId, stored = episode.parentConditionId),
            note = note.trimmingWhitespaces().ifEmpty { null },
        )
        if (store.updateEpisode(episode.id, patch)) {
            store.selectedEpisode?.takeIf { it.id == episode.id }?.let { onSaved?.invoke(it) }
            return true
        }
        saveError = store.lastError ?: localized("illness.save.failed")
        return false
    }
}

@Composable
fun EditEpisodeSheet(
    store: IllnessStore,
    episode: IllnessEpisodeDTO,
    onSaved: ((IllnessEpisodeDTO) -> Unit)? = null,
    state: EditEpisodeSheetState = remember { EditEpisodeSheetState(episode) },
) = HLSheetScaffold(
    localizedString("illness.edit.title"),
    action = HLSheetAction.save(isEnabled = state.canSave) { state.save(store, onSaved) },
    isDirty = state.isDirty,
) {
    // An episode is not its own parent.
    HLForm { state.Sections(lifecycles = state.lifecycles, parentCandidates = store.linkableEpisodes.filter { it.id != episode.id }) }
}
// inlined: parentCandidates, canSave, isDirty, formFingerprint, baseline: EpisodeForm.kt, both sheets have them
