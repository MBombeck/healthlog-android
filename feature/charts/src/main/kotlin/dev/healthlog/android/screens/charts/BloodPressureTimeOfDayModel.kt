package dev.healthlog.android.screens.charts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.BloodPressureTimeOfDay
import dev.healthlog.android.repositories.BloodPressureTimeOfDayRepository
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException

/**
 * The state of [BloodPressureTimeOfDaySection]. It lives as long as the page.
 * A range read before shows its answer at once and is read again behind it; a
 * new one keeps the last answer up, dimmed, until its own is there.
 */
class BloodPressureTimeOfDayModel(private val fetch: suspend (days: Int) -> BloodPressureTimeOfDay) {
    constructor(repository: BloodPressureTimeOfDayRepository) : this({ days -> repository.fetch(days) })

    sealed interface Phase {
        data object Loading : Phase
        data class Loaded(val summary: BloodPressureTimeOfDay) : Phase

        /** Not readable here: the module is off, or a share without measurements. */
        data class Disabled(val reason: String?) : Phase
        data object Failed : Phase

        /** The server does not have the route after all. */
        data object Absent : Phase
    }

    var phase: Phase by mutableStateOf(Phase.Loading)
        private set
    var isRefreshing by mutableStateOf(false)
        private set

    /** The window the answer on screen was read for. */
    var shownDays: Int? by mutableStateOf(null)
        private set
    private val memo = mutableMapOf<Int, BloodPressureTimeOfDay>()

    /** A cancelled read leaves everything to the next one. */
    suspend fun load(days: Int) {
        memo[days]?.let {
            phase = Phase.Loaded(it)
            shownDays = days
        }
        if (phase is Phase.Loaded) isRefreshing = true else phase = Phase.Loading
        try {
            val answer = fetch(days)
            memo[days] = answer
            phase = Phase.Loaded(answer)
            shownDays = days
            isRefreshing = false
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (isCancellation(failure)) return
            isRefreshing = false
            val next = phase(failure, cached = memo[days])
            phase = next
            shownDays = if (next is Phase.Loaded) days else null
        }
    }

    companion object {
        /** A refusal closes the section, a 404 removes it, anything else can be tried again. A held answer stays up. */
        fun phase(after: Exception, cached: BloodPressureTimeOfDay?): Phase = when {
            after is HLError.ModuleDisabled -> Phase.Disabled(null)
            after is HLError.Server && after.status == 403 -> Phase.Disabled(null)
            after is HLError.Server && after.status == 404 -> Phase.Absent
            cached != null -> Phase.Loaded(cached)
            else -> Phase.Failed
        }

        fun isCancellation(error: Exception): Boolean = error is CancellationException || error is HLError.Canceled
    }
}
