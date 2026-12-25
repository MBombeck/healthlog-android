package dev.healthlog.android.screens.insights.sub

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.SleepNightDTO
import dev.healthlog.android.models.SleepRatingLevel
import dev.healthlog.android.repositories.SleepNightRepository
import dev.healthlog.android.util.HLError

/** Where a night comes from: first the one read before, then the server. */
class SleepNightSource(val cached: suspend (String?) -> SleepNightDTO?, val fresh: suspend (String?) -> SleepNightDTO) {
    constructor(repository: SleepNightRepository) : this({ repository.cachedNight(forDayKey = it) }, { repository.night(forDayKey = it) })
}

/** The night on the page. The answer for a night someone has already left is dropped. */
class SleepHypnogramLoader(initialNight: SleepNightDTO? = null) {
    var night: SleepNightDTO? by mutableStateOf(initialNight)
        private set
    var isLoading by mutableStateOf(initialNight == null)
        private set
    var loadError by mutableStateOf(false)
        private set
    var latestDayKey: String? by mutableStateOf(initialNight?.let { SleepHypnogramScreen.anchorDayKey(it) })
        private set
    private var generation = 0

    suspend fun load(dayKey: String?, from: SleepNightSource?) {
        val token = ++generation
        if (from == null) {
            isLoading = false
            return
        }
        loadError = false
        val cached = from.cached(dayKey)
        if (token != generation) return
        night = cached
        isLoading = cached == null
        try {
            val fresh = from.fresh(dayKey)
            if (token != generation) return
            night = fresh
            if (dayKey == null) SleepHypnogramScreen.anchorDayKey(fresh)?.let { latestDayKey = it }
        } catch (_: HLError) {
            if (token != generation) return
            if (night == null) loadError = true
        }
        isLoading = false
    }

    /** The answer just given, on the night it was given for. */
    fun applyRating(level: SleepRatingLevel, dayKey: String) {
        val shown = night ?: return
        if (SleepHypnogramScreen.anchorDayKey(shown) == dayKey) night = shown.with(rating = level.rawValue)
    }
    // inlined: isCurrent: the comparison with generation; a cancelled coroutine never comes back here
}
