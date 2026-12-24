package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.DayWeather
import dev.healthlog.android.models.MovementDay
import dev.healthlog.android.models.environment.EnvironmentContextSummaryDTO
import dev.healthlog.android.repositories.MovementRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.KnownServerVersion
import kotlinx.coroutines.CancellationException

/**
 * The stored weather of one day for a person without a movement day on screen.
 *
 * With Dawarich connected the weather stands under the way of the day and
 * follows it. Without it nobody picked a day, so the weather the server sends in
 * the same answer was never read. This store reads it from the last day the
 * overview reports and steps one day back or forward.
 *
 * There is no key for it; the read goes out only to a server that sends the
 * block, so an older one sees no extra request. A last day without a block shows
 * no section.
 */
class DayWeatherStore(
    private val fetch: suspend (String) -> DayWeather?,
    private val isServed: () -> Boolean = { KnownServerVersion.isAtLeast(minimumServerVersion) },
    private val today: () -> String = { MovementDay.today() },
) {
    constructor(repository: MovementRepository) : this(fetch = { repository.weather(on = it) })

    sealed interface Phase {
        /** Nothing to show: not asked, an older server, or no block. */
        data object Hidden : Phase
        data object Loading : Phase

        /** Null when nothing is stored for this day. */
        data class Loaded(val weather: DayWeather?) : Phase
        data object Failed : Phase
    }

    var phase: Phase by mutableStateOf(Phase.Hidden)
        private set
    var selectedDay: String? by mutableStateOf(null)
        private set
    private val memo = mutableMapOf<String, DayWeather?>()

    // MARK: - Switcher bounds

    /**
     * Always open: the server names how many days it holds, not the first one,
     * and the stored days have gaps. A bound guessed from the count would lock
     * real days away; a day without a row says so instead.
     */
    val canGoBack: Boolean
        get() = selectedDay?.let { MovementDay.shift(it, by = -1) } != null

    val canGoForward: Boolean
        get() = selectedDay?.let { MovementDay.shift(it, by = 1) }?.let { it <= today() } ?: false

    // MARK: - Loading

    /**
     * Reads or drops the weather after the way of the day was read. A day with
     * one shows its own weather. After a failed read nobody knows which of the
     * two it is, so nothing is added.
     */
    suspend fun follow(movement: MovementStore.Phase, context: EnvironmentContextSummaryDTO) = when (movement) {
        MovementStore.Phase.hidden, MovementStore.Phase.notConnected, MovementStore.Phase.noData -> load(context = context)
        MovementStore.Phase.loading, MovementStore.Phase.failed, MovementStore.Phase.ready -> hide()
    }

    /** Reads the selected day again, or the last stored day of the overview the first time. A refresh that fails keeps what is on screen. */
    suspend fun load(context: EnvironmentContextSummaryDTO) {
        val latest = context.latestDate
        if (!isServed() || context.days <= 0 || latest == null) return hide()
        selectedDay?.let { return read(it) }
        val day = minOf(latest, today())
        try {
            val weather = fetch(day)
            if (weather == null || !weather.hasContent) return hide()
            memo[day] = weather
            selectedDay = day
            phase = Phase.Loaded(weather)
        } catch (cancellation: CancellationException) {
            hide()
            throw cancellation
        } catch (_: Exception) {
            // The section opens with a day it can show; until then it is away.
            hide()
        }
    }

    /** One day back for less than zero, else one forward, within the bounds. */
    suspend fun step(by: Int) {
        if (if (by < 0) !canGoBack else !canGoForward) return
        val next = selectedDay?.let { MovementDay.shift(it, by = if (by < 0) -1 else 1) } ?: return
        selectedDay = next
        read(next)
    }

    suspend fun retry() {
        selectedDay?.let { read(it) }
    }

    /** Drops the section, for a day that carries the weather itself. */
    fun hide() {
        phase = Phase.Hidden
        selectedDay = null
    }

    private suspend fun read(day: String) {
        phase = if (day in memo) Phase.Loaded(memo[day]) else Phase.Loading
        try {
            val weather = fetch(day)
            memo[day] = weather
            if (selectedDay == day) phase = Phase.Loaded(weather)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (error is HLError.Canceled || selectedDay != day || day in memo) return
            phase = Phase.Failed
        }
    }

    companion object {
        /** The first server that sends the block. */
        const val minimumServerVersion = "1.51.0"
    }
}
