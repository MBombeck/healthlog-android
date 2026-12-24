package dev.healthlog.android.stores

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.prefersSeriesForRecent
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.Task
import kotlinx.coroutines.CancellationException

// The steps of the widgets of iOS. The pages read their series themselves, so
// this one is read only while something shows it, see `showsSeriesBacked`:
// Insights and a start of the app ask for nothing nobody sees.

/** Starts the read beside the page of the last readings and does not hold it up. */
internal fun MeasurementsStore.refreshSeriesBackedKinds(lease: AuthenticatedSessionLease) {
    val previous = seriesHydrationTask
    previous?.cancel()
    seriesHydrationTask = Task {
        previous?.join()
        if (showsSeriesBacked()) hydrateSeriesBackedKinds(lease)
    }
}

/** A failure leaves what is shown. */
internal suspend fun MeasurementsStore.hydrateSeriesBackedKinds(lease: AuthenticatedSessionLease) {
    for (kind in MetricKind.entries.filter { it.prefersSeriesForRecent }) {
        try {
            lease.requireCurrent()
            val samples = repo.recent(kind = kind, limit = 400)
            lease.requireCurrent()
            seriesBackedByKind = seriesBackedByKind + (kind to samples)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (!lease.isCurrent()) return
            HLLog.api.warning("Series-backed recent fetch failed for ${kind.rawValue}: ${error.asHLError().logLabel}")
        }
    }
}
