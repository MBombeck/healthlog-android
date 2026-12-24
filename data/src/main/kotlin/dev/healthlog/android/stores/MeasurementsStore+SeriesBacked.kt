package dev.healthlog.android.stores

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.prefersSeriesForRecent
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.HLLog
import kotlinx.coroutines.CancellationException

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

/** The readings of one kind, from where it has them all. */
fun MeasurementsStore.samples(forKind: MetricKind): List<Measurement> =
    if (forKind.prefersSeriesForRecent) seriesBackedByKind[forKind].orEmpty() else recent.filter { it.kind == forKind }
