package dev.healthlog.android.repositories

import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.ProfileDay
import java.time.ZoneId

/** Readings: what the server has, and what was entered here. An actor in Swift, without state here. */
class MeasurementsRepository(
    internal val api: APIClientProtocol,
    /** Without it every reading asks the server. */
    internal val swr: SWRCoordinator? = null,
    /** Sends the series of one window together where the server offers it. */
    internal val seriesBatcher: MeasurementSeriesBatcher = MeasurementSeriesBatcher(api),
    /** Where a write waits. Without it this one only reads. */
    private val outbox: OutboxQueue? = null,
    /** The start page is stored by the day of the account. */
    internal val profileTimeZone: () -> ZoneId = { ProfileDay.timeZone },
) {
    /** `MetricKind.displayName`, for a sentence with the name of a kind. It stands beside the colours of the kinds, so the app hands it in. */
    var displayName: (MetricKind) -> String = { it.rawValue }

    internal val writes: OutboxQueue
        get() = outbox ?: throw HLError.ServerNotConfigured

    companion object
}

// omitted: MeasurementDeletionReconciler, reconcileDeletedExternalIDs: deletions of the health store, with the sync module
// omitted: encoder: hlJson writes every body
// omitted: setProfileTimeZoneProvider: `ProfileDay.timeZone` is the zone of the account everywhere
