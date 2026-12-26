package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.custommetrics.CustomMetricCreate
import dev.healthlog.android.models.custommetrics.CustomMetricDTO
import dev.healthlog.android.models.custommetrics.CustomMetricEntryCreate
import dev.healthlog.android.models.custommetrics.CustomMetricEntryDTO
import dev.healthlog.android.models.custommetrics.CustomMetricEntryPatch
import dev.healthlog.android.models.custommetrics.CustomMetricPatch
import dev.healthlog.android.models.records.over
import dev.healthlog.android.repositories.CustomMetricsRepository
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.makeProvisionalEntityID
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.localizedCaseInsensitiveOrder
import kotlinx.coroutines.CancellationException

/**
 * The metrics a person defines, and the values of the one that is open. A
 * deleted metric can be taken back: defined again under its name, the server
 * brings it back with its values. A deleted value cannot.
 */
class CustomMetricsStore(private val repository: CustomMetricsRepository, private val undo: UndoCoordinator? = null) : LogoutClearable {
    var metrics: List<CustomMetricDTO> by mutableStateOf(emptyList())
        private set

    /** The newest first. */
    var entriesByMetric: Map<String, List<CustomMetricEntryDTO>> by mutableStateOf(emptyMap())
        private set
    var entryTotalByMetric: Map<String, Int> by mutableStateOf(emptyMap())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isLoadingEntries by mutableStateOf(false)
        private set
    var lastError: String? by mutableStateOf(null)
        private set

    /** Said under the field and not above the page. */
    var lastErrorWasDuplicateName by mutableStateOf(false)
        private set
    private var isReloading = false

    /** The names changed, and with them what can be said or tapped outside of the app: "Log <metric> in HealthLog". */
    var onNamesDidChange: ((List<String>) -> Unit)? = null

    // MARK: - Reads

    suspend fun load() {
        if (isReloading) return
        isReloading = true
        isLoading = true
        try {
            val response = repository.customMetrics()
            val names = response.customMetrics.map { it.name }
            val namesChanged = names != metrics.map { it.name }
            metrics = response.customMetrics
            if (namesChanged) onNamesDidChange?.invoke(names)
            lastError = null
            lastErrorWasDuplicateName = false
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            applyError(error)
        } finally {
            isLoading = false
            isReloading = false
        }
    }

    suspend fun loadEntries(metricID: String) {
        isLoadingEntries = true
        try {
            val response = repository.entries(metricID = metricID, limit = entriesPageSize, offset = 0, sortDir = "desc")
            entriesByMetric = entriesByMetric + (metricID to response.entries)
            entryTotalByMetric = entryTotalByMetric + (metricID to response.meta.total)
            lastError = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            applyError(error)
        } finally {
            isLoadingEntries = false
        }
    }

    suspend fun loadMoreEntries(metricID: String) {
        val loaded = entries(`for` = metricID).size
        if (!hasMoreEntries(`for` = metricID) || isLoadingEntries) return
        isLoadingEntries = true
        try {
            val response = repository.entries(metricID = metricID, limit = entriesPageSize, offset = loaded, sortDir = "desc")
            entriesByMetric = entriesByMetric + (metricID to entries(`for` = metricID) + response.entries)
            entryTotalByMetric = entryTotalByMetric + (metricID to response.meta.total)
            lastError = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            applyError(error)
        } finally {
            isLoadingEntries = false
        }
    }

    fun metric(id: String): CustomMetricDTO? = metrics.firstOrNull { it.id == id }

    fun entries(`for`: String): List<CustomMetricEntryDTO> = entriesByMetric[`for`].orEmpty()

    fun hasMoreEntries(`for`: String): Boolean = entries(`for`).size < (entryTotalByMetric[`for`] ?: 0)

    // MARK: - Definition writes

    /** True also for one that waits: shown as a failure, somebody would save it a second time. */
    suspend fun createMetric(body: CustomMetricCreate): Boolean {
        lastError = null
        lastErrorWasDuplicateName = false
        // Made up here and sent along with the waiting row: a value logged for the metric meanwhile finds the real one by it.
        val clientEntityId = optimisticID()
        return write(
            onQueued = {
                metrics = (metrics + optimisticMetric(from = body, id = clientEntityId)).sortedWith(compareBy(localizedCaseInsensitiveOrder()) { it.name })
                lastError = null
                true
            },
        ) {
            repository.createMetric(body, clientEntityId = clientEntityId)
            load()
        }
    }

    suspend fun updateMetric(id: String, patch: CustomMetricPatch): Boolean {
        lastError = null
        lastErrorWasDuplicateName = false
        return write(
            onQueued = {
                metrics = metrics.map { if (it.id == id) it.applying(patch) else it }
                true
            },
        ) {
            repository.updateMetric(id, patch)
            load()
        }
    }

    /** What a write does when it waits in the outbox differs, what it does when it is refused does not. */
    private suspend fun write(
        onQueued: ((HLError) -> Boolean)? = null,
        onRefused: () -> Unit = {},
        change: suspend () -> Unit,
    ): Boolean = try {
        change()
        true
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        if (onQueued != null && error is HLError && error.shouldPersistToOutbox) {
            onQueued(error)
        } else {
            onRefused()
            applyError(error)
            false
        }
    }

    /** Gone at once, with an offer to take it back. A deletion that waits stays done. */
    suspend fun deleteMetric(id: String, undoMessage: String) {
        lastError = null
        val index = metrics.indexOfFirst { it.id == id }
        if (index < 0) return
        val removed = metrics[index]
        metrics = metrics.filterIndexed { position, _ -> position != index }
        undo?.enqueue(message = undoMessage) { reviveMetric(removed) }
        write(
            onQueued = { true },
            onRefused = {
                if (metric(id) == null) metrics = metrics.toMutableList().apply { add(minOf(index, size), removed) }
                undo?.dismiss(reason = UndoCoordinator.DismissReason.cancelled)
            },
        ) { repository.deleteMetric(id) }
    }

    /** As it was, with what the person agreed to. */
    private suspend fun reviveMetric(metric: CustomMetricDTO): Boolean = createMetric(
        CustomMetricCreate(
            name = metric.name, unit = metric.unit, targetLow = metric.targetLow, targetHigh = metric.targetHigh, decimals = metric.decimals,
            description = metric.description, correlationEnabled = metric.correlationEnabled,
        ),
    )

    // MARK: - Value writes

    suspend fun createEntry(metricID: String, body: CustomMetricEntryCreate): Boolean {
        lastError = null
        val clientEntryID = optimisticID()
        return write(
            onQueued = {
                val optimistic = optimisticEntry(from = body, id = clientEntryID, metricID = metricID, unit = metric(id = metricID)?.unit.orEmpty())
                val rows = (listOf(optimistic) + entries(`for` = metricID)).sortedByDescending { it.measuredAt }
                entriesByMetric = entriesByMetric + (metricID to rows)
                entryTotalByMetric = entryTotalByMetric + (metricID to (entryTotalByMetric[metricID] ?: 0) + 1)
                lastError = null
                true
            },
        ) {
            repository.createEntry(metricID, body, clientEntryID = clientEntryID)
            loadEntries(metricID)
            load()
        }
    }

    suspend fun updateEntry(metricID: String, entryID: String, patch: CustomMetricEntryPatch): Boolean {
        lastError = null
        return write(
            onQueued = {
                entriesByMetric = entriesByMetric + (metricID to entries(`for` = metricID).map { if (it.id == entryID) it.applying(patch) else it })
                true
            },
        ) {
            repository.updateEntry(metricID, entryID, patch)
            loadEntries(metricID)
            load()
        }
    }

    /** Nothing brings it back, so the page asks before it calls this. */
    suspend fun deleteEntry(metricID: String, entryID: String): Boolean {
        lastError = null
        val previous = entries(`for` = metricID)
        entriesByMetric = entriesByMetric + (metricID to previous.filter { it.id != entryID })
        entryTotalByMetric = entryTotalByMetric + (metricID to maxOf(0, (entryTotalByMetric[metricID] ?: 0) - 1))
        return write(
            onQueued = { true },
            onRefused = {
                entriesByMetric = entriesByMetric + (metricID to previous)
                entryTotalByMetric = entryTotalByMetric + (metricID to previous.size)
            },
        ) {
            repository.deleteEntry(metricID, entryID)
            load()
        }
    }

    // MARK: - Logout

    override fun clearOnLogout() {
        metrics = emptyList()
        entriesByMetric = emptyMap()
        entryTotalByMetric = emptyMap()
        isLoading = false
        isLoadingEntries = false
        isReloading = false
        lastError = null
        lastErrorWasDuplicateName = false
    }

    // MARK: - Private

    /** The replay finds what waits for it by the beginning of its id. */
    private fun optimisticID(): String = OutboxQueue.makeProvisionalEntityID()

    private fun optimisticMetric(from: CustomMetricCreate, id: String): CustomMetricDTO {
        val now = iso8601(HLClock.now())
        return CustomMetricDTO(
            id = id, name = from.name, unit = from.unit, targetLow = from.targetLow, targetHigh = from.targetHigh,
            decimals = from.decimals, description = from.description, correlationEnabled = from.correlationEnabled, createdAt = now,
            updatedAt = now, latest = null, entryCount = 0,
        )
    }

    private fun optimisticEntry(from: CustomMetricEntryCreate, id: String, metricID: String, unit: String): CustomMetricEntryDTO = CustomMetricEntryDTO(
        id = id, customMetricId = metricID, value = from.value, unit = unit, measuredAt = from.measuredAt, note = from.note,
        createdAt = iso8601(HLClock.now()),
    )

    private fun applyError(error: Exception) {
        lastErrorWasDuplicateName = CustomMetricsRepository.isDuplicateName(error)
        HLLog.ui.error("Custom-metrics write failed: ${(error as? HLError)?.logLabel ?: error.javaClass.simpleName}")
        lastError = HLError.userFacingText(error)
    }

    companion object {
        const val entriesPageSize = CustomMetricsRepository.entriesPageCap
    }
}

// What waits is shown as it will be. iOS 1.7 leaves the old value and tells a failure.

private fun CustomMetricDTO.applying(patch: CustomMetricPatch): CustomMetricDTO = copy(
    name = patch.name ?: name,
    unit = patch.unit ?: unit,
    targetLow = patch.targetLow.over(targetLow),
    targetHigh = patch.targetHigh.over(targetHigh),
    decimals = patch.decimals.over(decimals),
    description = patch.description.over(description),
    correlationEnabled = patch.correlationEnabled ?: correlationEnabled,
)

private fun CustomMetricEntryDTO.applying(patch: CustomMetricEntryPatch): CustomMetricEntryDTO =
    copy(value = patch.value ?: value, measuredAt = patch.measuredAt ?: measuredAt, note = patch.note.over(note))

// inlined: HealthLogAppShortcuts, updateAppShortcutParameters: `onNamesDidChange`, for the shortcuts of the system, which come later
// omitted: seedForTesting: a test fills the store over the network
