package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.IntradayPulseDTO
import dev.healthlog.android.repositories.IntradayPulseRepository
import dev.healthlog.android.screens.insights.IntradayDays
import dev.healthlog.android.util.LoadFreshness
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

/** The pulse of one day and the way to the days beside it. */
class IntradayPulseStore(private val repo: IntradayPulseRepository) : LogoutClearable {
    /** Counts the reads, so an older answer never lands on a newer day. */
    private var generation = 0

    /** The day [day] was asked for. */
    private var heldDateKey: String? by mutableStateOf(null)

    var day: IntradayPulseDTO? by mutableStateOf(null)
        private set

    /** Null while it goes along with today. */
    var selectedDateKey: String? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var hasSettledOnce by mutableStateOf(false)
        private set
    var loadFailed by mutableStateOf(false)
        private set

    val hasContent: Boolean
        get() = day?.hasContent ?: false

    val isPinnedToPastDay: Boolean
        get() = selectedDateKey != null

    fun isOnToday(`in`: ZoneId): Boolean = selectedDateKey == null || selectedDateKey == IntradayDays.dayKey(`in`)

    fun visibleDateKey(`in`: ZoneId): String = selectedDateKey ?: IntradayDays.dayKey(`in`)

    /** The held day if it is the one the card names. After a step or past midnight the old curve is held until the answer is in, and must not stand under the new day. */
    fun dayOnScreen(`in`: ZoneId): IntradayPulseDTO? = day.takeIf { heldDateKey == visibleDateKey(`in`) }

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
            val answer = repo.fetch(dateKey = dateKey, todayKey = todayKey)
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
        load(`in`)
    }

    /** Back on today it goes along with today again. */
    suspend fun goToNextDay(`in`: ZoneId) {
        val todayKey = IntradayDays.dayKey(`in`)
        val next = IntradayDays.nextDayKey(after = visibleDateKey(`in`), todayKey = todayKey) ?: return
        selectedDateKey = next.takeIf { it != todayKey }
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
    }
}
// inlined: refresh: load, since build 365
