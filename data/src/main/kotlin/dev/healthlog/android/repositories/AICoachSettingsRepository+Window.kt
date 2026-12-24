package dev.healthlog.android.repositories

import dev.healthlog.android.models.CoachDefaultWindow

suspend fun AICoachSettingsRepository.fetchCoachDefaultWindow(): CoachDefaultWindow? = CoachDefaultWindow.from(fetchCoachPrefsRaw())

/** Changes the window alone. */
suspend fun AICoachSettingsRepository.setCoachDefaultWindow(window: CoachDefaultWindow): CoachDefaultWindow? {
    val applied = window.applied(to = fetchCoachPrefsRaw())
    putCoachPrefs(applied) { fresh -> window.applied(to = fresh) }
    return CoachDefaultWindow.from(applied)
}
