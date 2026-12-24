package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.IntradayPulseDTO
import dev.healthlog.android.repositories.IntradayPulseRepository
import dev.healthlog.android.screens.insights.IntradayDays
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

/** The pulse of one day and the way to the days beside it. */
class IntradayPulseStore(private val repo: IntradayPulseRepository) : LogoutClearable {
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

    suspend fun load(`in`: ZoneId, force: Boolean = false) {
        if (!hasSettledOnce || force) refresh(`in`)
    }

    suspend fun goToPreviousDay(`in`: ZoneId) {
        selectedDateKey = IntradayDays.shift(visibleDateKey(`in`), by = -1) ?: return
        refresh(`in`)
    }

    /** Back on today it goes along with today again. */
    suspend fun goToNextDay(`in`: ZoneId) {
        val todayKey = IntradayDays.dayKey(`in`)
        val next = IntradayDays.nextDayKey(after = visibleDateKey(`in`), todayKey = todayKey) ?: return
        selectedDateKey = next.takeIf { it != todayKey }
        refresh(`in`)
    }

    /** A failure takes the curve away: it would stand under the name of another day. */
    suspend fun refresh(`in`: ZoneId) {
        isLoading = true
        try {
            day = repo.fetch(dateKey = selectedDateKey, todayKey = IntradayDays.dayKey(`in`))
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
    }
}
