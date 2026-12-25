package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.IntradayVitalDTO
import dev.healthlog.android.repositories.IntradayVitalRepository
import dev.healthlog.android.repositories.series
import dev.healthlog.android.screens.insights.IntradayDays
import dev.healthlog.android.util.LoadFreshness
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

/** The oxygen or the variability of one day, on the page of its metric. */
class IntradayVitalStore(val kind: IntradayVitalDTO.Kind, private val repo: IntradayVitalRepository) : LogoutClearable {
    /** Counts the reads, so an older answer never lands on a newer day. */
    private var generation = 0

    /** The day [day] was asked for. */
    private var heldDateKey: String? by mutableStateOf(null)

    var day: IntradayVitalDTO? by mutableStateOf(null)
        private set
    var selectedDateKey: String? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var hasSettledOnce by mutableStateOf(false)
        private set
    var loadFailed by mutableStateOf(false)
        private set

    /** From then on an empty day is shown as one, so there is a way back. */
    var hasStepped by mutableStateOf(false)
        private set

    fun isOnToday(`in`: ZoneId): Boolean = selectedDateKey == null || selectedDateKey == IntradayDays.dayKey(`in`)

    fun visibleDateKey(`in`: ZoneId): String = selectedDateKey ?: IntradayDays.dayKey(`in`)

    /** The day it opens on has nothing: then there is no card. */
    val hidesCard: Boolean
        get() = hidesCard(day = day, hasSettled = hasSettledOnce, loadFailed = loadFailed, hasStepped = hasStepped)

    /** The held day if it is the one the card names. After a step or past midnight the old curve is held until the answer is in, and must not stand under the new day. */
    fun dayOnScreen(`in`: ZoneId): IntradayVitalDTO? = day.takeIf { heldDateKey == visibleDateKey(`in`) }

    /**
     * Reads the visible day, also when one is on screen already: today's curve
     * grows by the hour. How often a page that comes back asks is its own
     * matter. True when an answer came. Only the newest read counts: one of
     * today that comes back after a step to another day is dropped.
     */
    suspend fun load(`in`: ZoneId): Boolean {
        generation += 1
        val started = generation
        val dateKey = selectedDateKey
        val todayKey = IntradayDays.dayKey(`in`)
        isLoading = true
        try {
            val answer = repo.fetch(kind = kind, dateKey = dateKey, todayKey = todayKey)
            if (started != generation) return false
            day = answer
            heldDateKey = dateKey ?: todayKey
            loadFailed = false
            hasSettledOnce = true
            return true
        } catch (cancellation: CancellationException) {
            // The page went before the answer. That changes nothing on the card.
            throw cancellation
        } catch (error: Exception) {
            if (started != generation) return false
            // The curve of this very day stands through a failed read, one of another day must not.
            if (heldDateKey != (dateKey ?: todayKey)) day = null
            loadFailed = true
            hasSettledOnce = true
            return LoadFreshness.arrived(despite = error)
        } finally {
            if (started == generation) isLoading = false
        }
    }

    suspend fun goToPreviousDay(`in`: ZoneId) {
        selectedDateKey = IntradayDays.shift(visibleDateKey(`in`), by = -1) ?: return
        hasStepped = true
        load(`in`)
    }

    suspend fun goToNextDay(`in`: ZoneId) {
        val todayKey = IntradayDays.dayKey(`in`)
        val next = IntradayDays.nextDayKey(after = visibleDateKey(`in`), todayKey = todayKey) ?: return
        selectedDateKey = next.takeIf { it != todayKey }
        hasStepped = true
        load(`in`)
    }

    override fun clearOnLogout() {
        // A read under way must not answer for the next account.
        generation += 1
        heldDateKey = null
        day = null
        selectedDateKey = null
        isLoading = false
        hasSettledOnce = false
        loadFailed = false
        hasStepped = false
    }

    companion object {
        fun hidesCard(day: IntradayVitalDTO?, hasSettled: Boolean, loadFailed: Boolean, hasStepped: Boolean): Boolean =
            hasSettled && !loadFailed && !hasStepped && day?.series.isNullOrEmpty()
    }
}
// inlined: refresh: load, since build 365
