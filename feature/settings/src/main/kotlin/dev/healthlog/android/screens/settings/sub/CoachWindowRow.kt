package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.CoachDefaultWindow
import dev.healthlog.android.models.labelKey
import dev.healthlog.android.stores.AICoachSettingsStore
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task

/** How far back the coach may read. The server holds every answer to it; "All" is no limit. */
@Composable
fun CoachWindowRow(store: AICoachSettingsStore, onWriteFinished: (stuck: Boolean, error: HLError?) -> Unit) {
    LaunchedEffect(store) { store.loadCoachDefaultWindow() }
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        HLFormPicker(
            localizedString("settings.coach.window.title"), store.coachDefaultWindow ?: CoachDefaultWindow.allTime,
            { chosen ->
                Task {
                    store.setCoachDefaultWindow(chosen)
                    onWriteFinished(store.coachDefaultWindow == chosen, store.error)
                }
            },
            CoachDefaultWindow.entries, Modifier.testTag("settings.coach.windowPicker"), enabled = store.coachDefaultWindow != null && !store.isWindowWriteInFlight,
        ) { localizedString(it.labelKey) }
        Text(localizedString("settings.coach.window.description"), HLTextRole.rowSubtitle)
    }
}

// inlined: HLAdaptiveStack, HLRowTitle: HLFormPicker stacks at the large text sizes
// omitted: ProgressView: the picker is dimmed while the change is on its way
// inlined: HLSpace.md 0 of 1: HLFormPicker
