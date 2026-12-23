package dev.healthlog.android.repositories

import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.services.APIClientProtocol

/** Readings. The pages of the proof only read them; writing comes with the page that does. */
class MeasurementsRepository(
    internal val api: APIClientProtocol,
    /** Without it every reading asks the server. */
    internal val swr: SWRCoordinator? = null,
    /** Sends the series of one window together where the server offers it. */
    internal val seriesBatcher: MeasurementSeriesBatcher = MeasurementSeriesBatcher(api),
) {
    companion object
}

// omitted: MeasurementDeletionReconciler, reconcileDeletedExternalIDs: deletions of the health store, with the sync module
// omitted: outbox, encoder, profileTimeZone, setProfileTimeZoneProvider: for the writes
