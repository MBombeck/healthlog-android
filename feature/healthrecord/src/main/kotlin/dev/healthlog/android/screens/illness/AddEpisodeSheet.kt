package dev.healthlog.android.screens.illness

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.illness.IllnessEpisodeCreate
import dev.healthlog.android.models.illness.IllnessLifecycle
import dev.healthlog.android.models.illness.IllnessType
import dev.healthlog.android.stores.IllnessStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces

class AddEpisodeSheetState : EpisodeFormState(
    label = "",
    type = IllnessType.infection,
    lifecycle = IllnessLifecycle.acute,
    onsetAt = HLClock.now(),
    resolvedAt = null,
    parentConditionId = null,
    note = "",
) {
    /** True when the sheet may close. */
    suspend fun save(store: IllnessStore): Boolean {
        saveError = null
        val body = IllnessEpisodeCreate(
            label = label.trimmingWhitespaces(),
            type = type,
            lifecycle = lifecycle,
            onsetAt = iso8601(onsetAt),
            resolvedAt = if (hasResolvedAt) iso8601(resolvedAt) else null,
            parentConditionId = parentConditionId.takeIf { lifecycle.allowsParent },
            note = note.trimmingWhitespaces().ifEmpty { null },
        )
        if (store.createEpisode(body) != null) return true
        saveError = store.lastError ?: localized("illness.save.failed")
        return false
    }
}

/** Opens a new episode, also one that is over already. */
@Composable
fun AddEpisodeSheet(store: IllnessStore, state: AddEpisodeSheetState = remember { AddEpisodeSheetState() }) = HLSheetScaffold(
    localizedString("illness.add.title"),
    action = HLSheetAction.add(isEnabled = state.canSave) { state.save(store) },
    isDirty = state.isDirty,
) {
    HLForm { state.Sections(lifecycles = IllnessLifecycle.allCases, parentCandidates = store.linkableEpisodes) }
}
