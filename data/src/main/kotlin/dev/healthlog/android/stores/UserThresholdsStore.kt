package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.ThresholdMetric
import dev.healthlog.android.models.ThresholdRange
import dev.healthlog.android.repositories.UserThresholdsRepository
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlinx.coroutines.CancellationException

/** The targets of a person, by the server's name of each metric. A change shows at once and goes back when the server refuses it. */
class UserThresholdsStore(private val repo: UserThresholdsRepository) : LogoutClearable {
    var effective: Map<String, ThresholdRange> by mutableStateOf(emptyMap())
        private set
    var overrides: Map<String, ThresholdRange> by mutableStateOf(emptyMap())
        private set

    /** Where a reset leads. */
    var defaults: Map<String, ThresholdRange> by mutableStateOf(emptyMap())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isSaving by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var lastLoadedAt: Instant? by mutableStateOf(null)
        private set

    suspend fun load() {
        isLoading = true
        error = null
        try {
            val dto = repo.fetch()
            effective = dto.effective
            overrides = dto.overrides
            defaults = dto.defaults
            lastLoadedAt = HLClock.now()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            isLoading = false
        }
    }

    suspend fun refresh() = load()

    /** The person's own, else the server's. */
    fun band(`for`: ThresholdMetric): ThresholdRange? = overrides[`for`.rawValue] ?: effective[`for`.rawValue]

    // MARK: - Editor write path

    /** What the server would refuse is never sent. False also for one that waits in the outbox; then it stays. */
    suspend fun updateThreshold(metric: ThresholdMetric, to: ThresholdRange): Boolean {
        val validated = validate(to, `for` = metric)
        if (validated == null) {
            error = HLError.Server(status = 422, code = "thresholds.invalid_range", message = localized("Value outside the valid range."))
            return false
        }
        val previousOverrides = overrides
        val previousEffective = effective
        overrides = overrides + (metric.rawValue to validated)
        effective = effective + (metric.rawValue to validated)
        return save {
            try {
                overrides = repo.update(mapOf(metric.rawValue to validated)).overrides
            } catch (failure: Exception) {
                if (!failure.asHLError().shouldPersistToOutbox) {
                    overrides = previousOverrides
                    effective = previousEffective
                }
                throw failure
            }
        }
    }

    /** Nothing changes before the server has done it. */
    suspend fun resetThreshold(metric: ThresholdMetric): Boolean = save {
        overrides = repo.reset(metric).overrides
        val default = defaults[metric.rawValue]
        effective = if (default != null) effective + (metric.rawValue to default) else effective - metric.rawValue
    }

    private suspend fun save(write: suspend () -> Unit): Boolean {
        isSaving = true
        error = null
        return try {
            write()
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
            false
        } finally {
            isSaving = false
        }
    }

    override fun clearOnLogout() {
        repo.invalidateCache()
        effective = emptyMap()
        overrides = emptyMap()
        defaults = emptyMap()
        isLoading = false
        isSaving = false
        error = null
        lastLoadedAt = null
    }

    companion object {
        /** Within the bounds, and the lower one below the upper. */
        fun validate(band: ThresholdRange, `for`: ThresholdMetric): ThresholdRange? {
            val allowed = `for`.bounds.min..`for`.bounds.max
            return band.takeIf { it.min in allowed && it.max in allowed && it.min < it.max }
        }
    }
}

// omitted: onBandsDidChange: the goal of the ring of steps on the widget
