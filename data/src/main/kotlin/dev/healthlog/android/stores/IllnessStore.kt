package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.illness.IllnessCorrelationDTO
import dev.healthlog.android.models.illness.IllnessDayLogDTO
import dev.healthlog.android.models.illness.IllnessDayLogUpsert
import dev.healthlog.android.models.illness.IllnessEpisodeCreate
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.models.illness.IllnessEpisodePatch
import dev.healthlog.android.models.illness.IllnessInsightsDTO
import dev.healthlog.android.repositories.IllnessRepository
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException

/** What the page of an episode says about its logged days. */
sealed interface IllnessDayLogTimelineState {
    data object Loading : IllnessDayLogTimelineState
    data object Error : IllnessDayLogTimelineState
    data object Empty : IllnessDayLogTimelineState

    /** The newest first. */
    data class Loaded(val dayLogs: List<IllnessDayLogDTO>) : IllnessDayLogTimelineState
}

/** The journal of illnesses, the episode that is open, and the look back over all of them. */
class IllnessStore(private val repository: IllnessRepository, private val undo: UndoCoordinator? = null) : LogoutClearable {
    var episodes: List<IllnessEpisodeDTO> by mutableStateOf(emptyList())
        private set
    var selectedEpisode: IllnessEpisodeDTO? by mutableStateOf(null)
        private set

    /** Of the open episode, by `YYYY-MM-DD`. */
    var dayLogsByDate: Map<String, IllnessDayLogDTO> by mutableStateOf(emptyMap())
        private set
    var correlation: IllnessCorrelationDTO? by mutableStateOf(null)
        private set
    var insights: IllnessInsightsDTO? by mutableStateOf(null)
        private set
    var isLoadingInsights by mutableStateOf(false)
        private set

    /** One request has ended, either way. */
    var hasLoadedInsights by mutableStateOf(false)
        private set
    var insightsError: HLError? by mutableStateOf(null)
        private set

    /** Counts the requests, so an older answer never takes the place of a newer one. */
    private var insightsRequest = 0
    var dayLogTimelineState: IllnessDayLogTimelineState by mutableStateOf(IllnessDayLogTimelineState.Empty)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isLoadingCorrelation by mutableStateOf(false)
        private set

    /** The server says the module is off. */
    var isDisabled by mutableStateOf(false)
        private set
    var lastError: String? by mutableStateOf(null)
        private set

    /** The last refusal was "a chronic condition has no end". */
    var lastErrorWasChronicNoResolve by mutableStateOf(false)
        private set
    private var isReloading = false

    val hasActiveEpisode: Boolean
        get() = episodes.any { it.isActive }

    val activeEpisodes: List<IllnessEpisodeDTO>
        get() = episodes.filter { it.isActive }

    val resolvedEpisodes: List<IllnessEpisodeDTO>
        get() = episodes.filter { !it.isActive }

    suspend fun load(includeResolved: Boolean = true) {
        if (isReloading) return
        isReloading = true
        isLoading = true
        try {
            episodes = repository.episodes(includeResolved = includeResolved)
            isDisabled = false
            lastError = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            applyError(error)
        } finally {
            isLoading = false
            isReloading = false
        }
    }

    suspend fun loadInsights(windowDays: Int? = null, includeRecoveryGap: Boolean = false) {
        // The page and a pull can ask at the same time. Only the newest request writes and ends the loading.
        insightsRequest += 1
        val request = insightsRequest
        isLoadingInsights = true
        try {
            val value = repository.insights(windowDays = windowDays, includeRecoveryGap = includeRecoveryGap)
            if (request != insightsRequest) return
            isLoadingInsights = false
            insights = value
            insightsError = null
            hasLoadedInsights = true
        } catch (cancellation: CancellationException) {
            // The page went away. That says nothing about the server.
            if (request == insightsRequest) isLoadingInsights = false
            throw cancellation
        } catch (error: Exception) {
            if (request != insightsRequest) return
            isLoadingInsights = false
            if (error == HLError.Canceled) return
            hasLoadedInsights = true
            when {
                IllnessRepository.isIllnessDisabled(error) -> applyError(error)
                // A server without the route has nothing to show, which is no failure.
                error is HLError.Server && error.status == 404 -> {
                    insights = null
                    insightsError = null
                }
                // What is on the page stays there.
                else -> insightsError = error.asHLError()
            }
        }
    }

    suspend fun select(episode: IllnessEpisodeDTO) {
        selectedEpisode = episode
        correlation = null
        // First empty, so no row of another episode ever stands here.
        dayLogsByDate = emptyMap()
        loadDayLogs(episodeId = episode.id)
        loadCorrelation(episodeId = episode.id)
    }

    suspend fun loadDayLogs(episodeId: String) {
        dayLogsByDate = emptyMap()
        dayLogTimelineState = IllnessDayLogTimelineState.Loading
        try {
            dayLogsByDate = repository.dayLogs(episodeId = episodeId).dayLogs.associateBy { it.date }
            val sorted = sortedDayLogs()
            dayLogTimelineState = if (sorted.isEmpty()) IllnessDayLogTimelineState.Empty else IllnessDayLogTimelineState.Loaded(sorted)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (IllnessRepository.isIllnessDisabled(error)) applyError(error) else dayLogTimelineState = IllnessDayLogTimelineState.Error
        }
    }

    private fun sortedDayLogs(): List<IllnessDayLogDTO> = dayLogsByDate.values.sortedByDescending { it.date }

    /** Without findings the section is not there, whatever the reason. */
    suspend fun loadCorrelation(episodeId: String) {
        isLoadingCorrelation = true
        try {
            correlation = repository.correlation(episodeId = episodeId)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (IllnessRepository.isIllnessDisabled(error)) applyError(error) else correlation = null
        } finally {
            isLoadingCorrelation = false
        }
    }

    suspend fun dayLog(episodeId: String, date: String): IllnessDayLogDTO? = repository.dayLog(episodeId = episodeId, date = date)

    suspend fun createEpisode(body: IllnessEpisodeCreate): IllnessEpisodeDTO? {
        lastError = null
        return try {
            val created = repository.createEpisode(body)
            load()
            created
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            applyError(error)
            null
        }
    }

    suspend fun updateEpisode(id: String, patch: IllnessEpisodePatch): Boolean {
        lastError = null
        return try {
            val updated = repository.updateEpisode(id, patch)
            if (selectedEpisode?.id == id) selectedEpisode = updated
            load()
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            applyError(error)
            false
        }
    }

    suspend fun resolveEpisode(id: String, resolvedAt: String? = null): Boolean {
        lastError = null
        lastErrorWasChronicNoResolve = false
        return try {
            val resolved = repository.resolveEpisode(id, resolvedAt = resolvedAt)
            if (selectedEpisode?.id == id) selectedEpisode = resolved
            load()
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            applyError(error)
            false
        }
    }

    /** Gone at once, with the way back. A deletion that failed puts the row back, also when it waits in the outbox: the page then says so. */
    suspend fun deleteEpisode(episode: IllnessEpisodeDTO, undoMessage: String) {
        lastError = null
        val index = episodes.indexOfFirst { it.id == episode.id }
        if (index < 0) return
        val removed = episodes[index]
        episodes = episodes.filterIndexed { at, _ -> at != index }
        undo?.enqueue(message = undoMessage) { restore(removed) }
        try {
            repository.deleteEpisode(episode.id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (episodes.none { it.id == removed.id }) {
                episodes = episodes.toMutableList().apply { add(minOf(index, size), removed) }
            }
            undo?.dismiss(reason = UndoCoordinator.DismissReason.cancelled)
            applyError(error)
        }
    }

    private suspend fun restore(episode: IllnessEpisodeDTO) {
        lastError = null
        try {
            repository.restore(episode.id)
            load()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            applyError(error)
        }
    }

    suspend fun upsertDayLog(episodeId: String, body: IllnessDayLogUpsert): Boolean {
        lastError = null
        return try {
            val stored = repository.upsertDayLog(episodeId = episodeId, body)
            dayLogsByDate = dayLogsByDate + (stored.date to stored)
            dayLogTimelineState = IllnessDayLogTimelineState.Loaded(sortedDayLogs())
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            applyError(error)
            false
        }
    }

    override fun clearOnLogout() {
        clearContent()
        // iOS leaves the state of the summary; the next account would read it as its own.
        insightsRequest += 1
        isLoadingInsights = false
        hasLoadedInsights = false
        insightsError = null
        isLoading = false
        isLoadingCorrelation = false
        isReloading = false
        isDisabled = false
        lastError = null
        lastErrorWasChronicNoResolve = false
    }

    private fun clearContent() {
        episodes = emptyList()
        selectedEpisode = null
        dayLogsByDate = emptyMap()
        correlation = null
        insights = null
        dayLogTimelineState = IllnessDayLogTimelineState.Empty
    }

    private fun applyError(error: Exception) {
        if (IllnessRepository.isIllnessDisabled(error)) {
            isDisabled = true
            clearContent()
            lastError = null
            lastErrorWasChronicNoResolve = false
            return
        }
        lastErrorWasChronicNoResolve = IllnessRepository.isChronicNoResolve(error)
        HLLog.ui.error("Illness write failed: $error")
        lastError = HLError.userFacingText(error)
    }
}
// omitted: seedForTesting: the tests answer the requests
