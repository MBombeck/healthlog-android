package dev.healthlog.android.screens.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LifecycleResumeEffect

/** `.onChange(of: scenePhase)` for `active`: not when the page opens, only when the app comes back. */
@Composable
internal fun OnForeground(action: () -> Unit) {
    val state = remember { Away() }
    LifecycleResumeEffect(Unit) {
        if (state.wasAway) action()
        state.wasAway = false
        onPauseOrDispose { state.wasAway = true }
    }
}

private class Away {
    var wasAway = false
}
