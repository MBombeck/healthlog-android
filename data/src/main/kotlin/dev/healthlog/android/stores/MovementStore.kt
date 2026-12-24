package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.DawarichStatus
import dev.healthlog.android.models.DayMovement
import dev.healthlog.android.models.DayRead
import dev.healthlog.android.models.DayWeather
import dev.healthlog.android.models.MovementBlockAbsent
import dev.healthlog.android.models.MovementDay
import dev.healthlog.android.repositories.MovementRepository
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException

/** The section "out and about" and the day it shows. It lives as long as its page. */
class MovementStore(
    private val fetchStatus: suspend () -> DawarichStatus,
    private val fetchDay: suspend (String) -> DayRead,
    private val today: () -> String = { MovementDay.today() },
) {
    enum class Phase {
        loading,

        /** No section: the record of somebody else, the module off, a server without it. */
        hidden,
        notConnected,

        /** Connected, but no day is stored yet. */
        noData,

        /** The connection could not be read, and nothing is there to show. */
        failed,

        /** A day is chosen; [dayPhase] says what it shows. */
        ready,
    }

    sealed interface DayPhase {
        data object Loading : DayPhase

        /** Null: the server has nothing for the day. */
        data class Loaded(val movement: DayMovement?) : DayPhase
        data object Failed : DayPhase
    }

    var phase by mutableStateOf(Phase.loading)
        private set
    var dayPhase: DayPhase by mutableStateOf(DayPhase.Loading)
        private set
    var selectedDay: String? by mutableStateOf(null)
        private set
    var status: DawarichStatus? by mutableStateOf(null)
        private set
    var weather: DayWeather? by mutableStateOf(null)
        private set
    private val memo = mutableMapOf<String, DayRead>()

    /** As far as the oldest day that is stored. */
    val canGoBack: Boolean
        get() {
            val previous = selectedDay?.takeIf { phase == Phase.ready }?.let { MovementDay.shift(it, by = -1) } ?: return false
            return status?.oldestDay?.let { previous >= it } ?: true
        }

    /** As far as today. */
    val canGoForward: Boolean
        get() = selectedDay?.takeIf { phase == Phase.ready }?.let { MovementDay.shift(it, by = 1) }?.let { it <= today() } == true

    /** The connection first, then the chosen day: the newest one the first time, the same one after that. */
    suspend fun load() {
        try {
            val current = fetchStatus()
            status = current
            val latest = current.latestDay
            if (!current.connected || latest == null) {
                phase = if (current.connected) Phase.noData else Phase.notConnected
                selectedDay = null
                return
            }
            val day = selectedDay ?: minOf(latest, today())
            selectedDay = day
            loadDay(day)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            when {
                error == HLError.Canceled -> Unit
                closesSection(error) -> phase = Phase.hidden
                phase != Phase.ready -> phase = Phase.failed
            }
        }
    }

    /** One day back or forth. */
    suspend fun step(by: Int) {
        if (!(if (by < 0) canGoBack else canGoForward)) return
        val next = selectedDay?.let { MovementDay.shift(it, by = if (by < 0) -1 else 1) } ?: return
        selectedDay = next
        loadDay(next)
    }

    suspend fun retry() {
        val day = selectedDay
        if (phase == Phase.ready && day != null) {
            loadDay(day)
        } else {
            phase = Phase.loading
            load()
        }
    }

    private suspend fun loadDay(day: String) {
        val cached = memo[day]
        dayPhase = if (cached == null) DayPhase.Loading else DayPhase.Loaded(cached.movement)
        weather = cached?.weather
        try {
            val read = fetchDay(day)
            memo[day] = read
            if (selectedDay != day) return
            dayPhase = DayPhase.Loaded(read.movement)
            weather = read.weather
            phase = Phase.ready
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (error == HLError.Canceled) return
            if (closesSection(error)) {
                phase = Phase.hidden
                return
            }
            if (selectedDay != day) return
            if (day !in memo) dayPhase = DayPhase.Failed
            phase = Phase.ready
        }
    }

    companion object {
        operator fun invoke(repository: MovementRepository) = MovementStore(fetchStatus = repository::status, fetchDay = repository::day)

        /** A refusal, or a server that has no movement. */
        internal fun closesSection(error: Exception): Boolean =
            error is MovementBlockAbsent || error is HLError.ModuleDisabled || error is HLError.Server && (error.status == 403 || error.status == 404)
    }
}
// inlined: isCancellation: a cancellation passes through, HLError.Canceled is asked for where it matters
