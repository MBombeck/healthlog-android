package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.IntradayVitalDTO
import dev.healthlog.android.repositories.IntradayVitalRepository
import dev.healthlog.android.repositories.series
import dev.healthlog.android.screens.insights.IntradayDays
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

/** The oxygen or the variability of one day, on the page of its metric. */
class IntradayVitalStore(val kind: IntradayVitalDTO.Kind, private val repo: IntradayVitalRepository) : LogoutClearable {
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

    suspend fun load(`in`: ZoneId) {
        if (!hasSettledOnce) refresh(`in`)
    }

    suspend fun goToPreviousDay(`in`: ZoneId) {
        selectedDateKey = IntradayDays.shift(visibleDateKey(`in`), by = -1) ?: return
        hasStepped = true
        refresh(`in`)
    }

    suspend fun goToNextDay(`in`: ZoneId) {
        val todayKey = IntradayDays.dayKey(`in`)
        val next = IntradayDays.nextDayKey(after = visibleDateKey(`in`), todayKey = todayKey) ?: return
        selectedDateKey = next.takeIf { it != todayKey }
        hasStepped = true
        refresh(`in`)
    }

    suspend fun refresh(`in`: ZoneId) {
        isLoading = true
        try {
            day = repo.fetch(kind = kind, dateKey = selectedDateKey, todayKey = IntradayDays.dayKey(`in`))
            loadFailed = false
            hasSettledOnce = true
        } catch (cancellation: CancellationException) {
            // The page went before the answer. iOS stops at a failure with a button then; here the way back asks again.
            day = null
            hasSettledOnce = false
            throw cancellation
        } catch (_: Exception) {
            day = null
            loadFailed = true
            hasSettledOnce = true
        } finally {
            isLoading = false
        }
    }

    override fun clearOnLogout() {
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
