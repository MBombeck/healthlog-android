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
import dev.healthlog.android.models.illness.IllnessLifecycle
import dev.healthlog.android.repositories.IllnessRepository
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.isProvisionalEntityID
import dev.healthlog.android.repositories.isWaitingInQueue
import dev.healthlog.android.repositories.makeProvisionalEntityID
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.iso8601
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

    /** The same for the two reads of the selected episode: the end of an old one, its cancellation included, says nothing about the episode on screen. */
    private var dayLogsRequest = 0
    private var correlationRequest = 0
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

    /**
     * Whether an illness that is not chronic is open, from a fresh read that
     * leaves the state of the store alone. Null when the list could not be read;
     * false while the module is off.
     */
    suspend fun hasOpenNonChronicEpisode(): Boolean? = try {
        repository.episodes(includeResolved = false).any { it.isActive && it.lifecycle != IllnessLifecycle.chronicOngoing }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        if (IllnessRepository.isIllnessDisabled(error)) false else null
    }

    val hasActiveEpisode: Boolean
        get() = episodes.any { it.isActive }

    val activeEpisodes: List<IllnessEpisodeDTO>
        get() = episodes.filter { it.isActive }

    val resolvedEpisodes: List<IllnessEpisodeDTO>
        get() = episodes.filter { !it.isActive }

    /** Those another record can point to: the server has to know them. */
    val linkableEpisodes: List<IllnessEpisodeDTO>
        get() = episodes.filterNot { OutboxQueue.isProvisionalEntityID(it.id) }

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
        dayLogTimelineState = IllnessDayLogTimelineState.Empty
        loadDayLogs(episodeId = episode.id)
        if (selectedEpisode?.id != episode.id) return
        loadCorrelation(episodeId = episode.id)
    }

    suspend fun loadDayLogs(episodeId: String) {
        // The server does not know this episode yet: what was logged stands here and nowhere else.
        if (OutboxQueue.isProvisionalEntityID(episodeId)) return
        dayLogsByDate = emptyMap()
        dayLogTimelineState = IllnessDayLogTimelineState.Loading
        dayLogsRequest += 1
        val request = dayLogsRequest
        try {
            val list = repository.dayLogs(episodeId = episodeId)
            if (request != dayLogsRequest) return
            dayLogsByDate = list.dayLogs.associateBy { it.date }
            val sorted = sortedDayLogs()
            dayLogTimelineState = if (sorted.isEmpty()) IllnessDayLogTimelineState.Empty else IllnessDayLogTimelineState.Loaded(sorted)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (request != dayLogsRequest || error is HLError.Canceled) return
            if (IllnessRepository.isIllnessDisabled(error)) applyError(error) else dayLogTimelineState = IllnessDayLogTimelineState.Error
        }
    }

    private fun sortedDayLogs(): List<IllnessDayLogDTO> = dayLogsByDate.values.sortedByDescending { it.date }

    /** Without findings the section is not there, whatever the reason. */
    suspend fun loadCorrelation(episodeId: String) {
        if (OutboxQueue.isProvisionalEntityID(episodeId)) return
        isLoadingCorrelation = true
        correlationRequest += 1
        val request = correlationRequest
        try {
            val answer = repository.correlation(episodeId = episodeId)
            if (request != correlationRequest) return
            correlation = answer
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (request != correlationRequest || error is HLError.Canceled) return
            if (IllnessRepository.isIllnessDisabled(error)) applyError(error) else correlation = null
        } finally {
            if (request == correlationRequest) isLoadingCorrelation = false
        }
    }

    suspend fun dayLog(episodeId: String, date: String): IllnessDayLogDTO? =
        if (OutboxQueue.isProvisionalEntityID(episodeId)) dayLogsByDate[date] else repository.dayLog(episodeId = episodeId, date = date)

    /**
     * The new episode, also when it only waits for the network. iOS 1.7 calls that
     * a failure and keeps the sheet open: every further tap made one more of it.
     */
    suspend fun createEpisode(body: IllnessEpisodeCreate): IllnessEpisodeDTO? {
        lastError = null
        val clientEntityId = optimisticID()
        return try {
            val created = repository.createEpisode(body, clientEntityId = clientEntityId)
            load()
            created
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (error.isWaitingInQueue) return optimisticEpisode(body, clientEntityId).also { episodes = listOf(it) + episodes }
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
            if (error.isWaitingInQueue) return showChange(id) { it.applying(patch) }
            applyError(error)
            false
        }
    }

    /** What waits is shown as it will be. */
    private fun showChange(id: String, change: (IllnessEpisodeDTO) -> IllnessEpisodeDTO): Boolean {
        episodes = episodes.map { if (it.id == id) change(it) else it }
        selectedEpisode = selectedEpisode?.let { if (it.id == id) change(it) else it }
        return true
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
            if (error.isWaitingInQueue) return showChange(id) { it.copy(resolvedAt = resolvedAt ?: iso8601(HLClock.now())) }
            applyError(error)
            false
        }
    }

    /** Gone at once, with the way back. A refused deletion puts the row back; one that waits stands, where iOS 1.7 puts the row back and deletes it later. */
    suspend fun deleteEpisode(episode: IllnessEpisodeDTO, undoMessage: String) {
        lastError = null
        val index = episodes.indexOfFirst { it.id == episode.id }
        if (index < 0) return
        val removed = episodes[index]
        episodes = episodes.filterIndexed { at, _ -> at != index }
        undo?.enqueue(message = undoMessage) { restore(removed, index) }
        try {
            repository.deleteEpisode(episode.id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (error.isWaitingInQueue) return
            putBack(removed, index)
            undo?.dismiss(reason = UndoCoordinator.DismissReason.cancelled)
            applyError(error)
        }
    }

    private fun putBack(episode: IllnessEpisodeDTO, index: Int) {
        if (episodes.none { it.id == episode.id }) episodes = episodes.toMutableList().apply { add(minOf(index, size), episode) }
    }

    private suspend fun restore(episode: IllnessEpisodeDTO, index: Int) {
        lastError = null
        try {
            repository.restore(episode.id)
            load()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (error.isWaitingInQueue) return putBack(episode, index)
            applyError(error)
        }
    }

    suspend fun upsertDayLog(episodeId: String, body: IllnessDayLogUpsert): Boolean {
        lastError = null
        return try {
            show(repository.upsertDayLog(episodeId = episodeId, body))
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (error.isWaitingInQueue) {
                show(optimisticDayLog(episodeId, body))
                return true
            }
            applyError(error)
            false
        }
    }

    private fun show(dayLog: IllnessDayLogDTO) {
        dayLogsByDate = dayLogsByDate + (dayLog.date to dayLog)
        dayLogTimelineState = IllnessDayLogTimelineState.Loaded(sortedDayLogs())
    }

    private fun optimisticID(): String = OutboxQueue.makeProvisionalEntityID()

    private fun optimisticEpisode(from: IllnessEpisodeCreate, id: String): IllnessEpisodeDTO {
        val now = iso8601(HLClock.now())
        return IllnessEpisodeDTO(
            id = id, label = from.label, type = from.type, lifecycle = from.lifecycle ?: IllnessLifecycle.acute, onsetAt = from.onsetAt ?: now,
            resolvedAt = from.resolvedAt, parentConditionId = from.parentConditionId, note = from.note, createdAt = now, updatedAt = now,
        )
    }

    private fun optimisticDayLog(episodeId: String, from: IllnessDayLogUpsert): IllnessDayLogDTO = IllnessDayLogDTO(
        id = dayLogsByDate[from.date]?.id ?: optimisticID(), episodeId = episodeId, date = from.date, functionalImpact = from.functionalImpact,
        feverC = from.feverC, symptoms = from.symptoms, note = from.note, updatedAt = iso8601(HLClock.now()),
    )

    override fun clearOnLogout() {
        clearContent()
        dayLogsRequest += 1
        correlationRequest += 1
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

/** What the server makes of the patch: the last three are cleared by null. */
private fun IllnessEpisodeDTO.applying(patch: IllnessEpisodePatch): IllnessEpisodeDTO = copy(
    label = patch.label ?: label,
    type = patch.type ?: type,
    lifecycle = patch.lifecycle ?: lifecycle,
    onsetAt = patch.onsetAt ?: onsetAt,
    resolvedAt = patch.resolvedAt,
    parentConditionId = patch.parentConditionId,
    note = patch.note,
    updatedAt = iso8601(HLClock.now()),
)
// omitted: seedForTesting: the tests answer the requests
