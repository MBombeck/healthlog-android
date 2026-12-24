package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.NarrativeDTO
import dev.healthlog.android.repositories.NarrativeRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/** The review of a week and of a month, each with a life of its own. */
class NarrativeStore(private val repo: NarrativeRepository) : LogoutClearable {
    /** A period that is a key here has an answer, also when it is none. */
    var byPeriod: Map<NarrativeDTO.Period, NarrativeDTO?> by mutableStateOf(emptyMap())
        private set
    var loading: Set<NarrativeDTO.Period> by mutableStateOf(emptySet())
        private set
    var errored: Set<NarrativeDTO.Period> by mutableStateOf(emptySet())
        private set

    /** The server is writing one: "being prepared" instead of "none". */
    var warming: Set<NarrativeDTO.Period> by mutableStateOf(emptySet())
        private set
    var error: HLError? by mutableStateOf(null)
        private set

    /** Whether text of a model may be shown. If not, the stored one is passed by. */
    var modelNarrativeAvailable: (() -> Boolean)? = null
    private val revalidatePolls = mutableMapOf<NarrativeDTO.Period, Int>()
    private val revalidateTasks = mutableMapOf<NarrativeDTO.Period, Job>()

    fun narrative(`for`: NarrativeDTO.Period): NarrativeDTO.Narrative? = byPeriod[`for`]?.narrative
    fun hasSettled(period: NarrativeDTO.Period): Boolean = period in byPeriod
    fun isLoading(period: NarrativeDTO.Period): Boolean = period in loading
    fun hasErrored(period: NarrativeDTO.Period): Boolean = period in errored
    fun isWarming(period: NarrativeDTO.Period): Boolean = period in warming

    suspend fun load(period: NarrativeDTO.Period, locale: String, force: Boolean = false) {
        if (!force && hasSettled(period)) return
        loading = loading + period
        error = null
        errored = errored - period
        try {
            val dto = repo.fetch(period = period, locale = locale, bypassCache = !(modelNarrativeAvailable?.invoke() ?: true))
            val polls = revalidatePolls[period] ?: 0
            if (dto != null && dto.narrative == null && dto.revalidating == true && polls < maxRevalidatePolls) {
                revalidatePolls[period] = polls + 1
                warming = warming + period
                // Not settled: the page goes on waiting.
                val previous = revalidateTasks[period]
                revalidateTasks[period] = Task {
                    delay(revalidatePollDelay)
                    load(period, locale, force = true)
                }
                previous?.cancel()
                return
            }
            revalidatePolls.remove(period)
            revalidateTasks.remove(period)
            warming = warming - period
            byPeriod = byPeriod + (period to dto)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
            errored = errored + period
            warming = warming - period
        } finally {
            loading = loading - period
        }
    }

    suspend fun refresh(locale: String) {
        for (period in byPeriod.keys.ifEmpty { setOf(NarrativeDTO.Period.week) }) load(period, locale, force = true)
    }

    override fun clearOnLogout() {
        revalidateTasks.values.forEach { it.cancel() }
        revalidateTasks.clear()
        revalidatePolls.clear()
        byPeriod = emptyMap()
        loading = emptySet()
        errored = emptySet()
        warming = emptySet()
        error = null
    }

    private companion object {
        const val maxRevalidatePolls = 3

        /** Milliseconds. */
        const val revalidatePollDelay = 4000L
    }
}
