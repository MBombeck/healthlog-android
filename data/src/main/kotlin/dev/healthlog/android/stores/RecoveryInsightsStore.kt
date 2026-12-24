package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.RecoveryInsightsDTO
import dev.healthlog.android.models.RecoveryPageLayout
import dev.healthlog.android.models.of
import dev.healthlog.android.repositories.RecoveryInsightsRepository
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException

/** The page of the recovery: its numbers, and the readings under its two lines. */
class RecoveryInsightsStore(
    private val repo: RecoveryInsightsRepository,
    /** The readings of one kind, as its own page reads them. */
    private val readings: (suspend (MetricKind) -> List<Measurement>)? = null,
) : LogoutClearable {
    var family: RecoveryInsightsDTO? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var hasSettledOnce by mutableStateOf(false)
        private set
    var loadFailed by mutableStateOf(false)
        private set
    var trendReadings: Map<MetricKind, List<Measurement>> by mutableStateOf(emptyMap())
        private set

    val hasContent: Boolean
        get() = family?.hasContent ?: false

    val layout: RecoveryPageLayout
        get() = RecoveryPageLayout.of(family)

    /** The page of the variability shows the measure of the account, whichever it is. */
    fun displayKind(`for`: MetricKind, blocked: Set<MetricKind> = emptySet()): MetricKind =
        if (`for` == MetricKind.hrv) family?.hrvMeasure(blocked) ?: MetricKind.hrv else `for`

    /** The other one, when there are readings of both. */
    fun otherHRVMeasure(besides: MetricKind): MetricKind? =
        MetricKind.hrv.takeIf { besides == MetricKind.hrvRMSSD && family?.hrvMeasuresWithReadings?.contains(it) == true }

    suspend fun load() = load(forceRevalidate = false)

    suspend fun refresh() = load(forceRevalidate = true)

    override fun clearOnLogout() {
        family = null
        trendReadings = emptyMap()
        isLoading = false
        loadFailed = false
        hasSettledOnce = false
    }

    private suspend fun load(forceRevalidate: Boolean) {
        isLoading = true
        try {
            try {
                family = repo.fetch(forceRevalidate = forceRevalidate)
                loadFailed = false
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                loadFailed = family == null
                if (family == null) return
            }
            val readings = readings ?: return
            // A line that fails is missing, its card stays.
            for (kind in layout.trendKinds) tryOrNull { readings(kind) }?.let { trendReadings = trendReadings + (kind to it) }
        } finally {
            isLoading = false
            hasSettledOnce = true
        }
    }
}

// omitted: seedFamilyForTesting: tests answer the request
// inlined: ReadingsLoader: the type of `readings`
