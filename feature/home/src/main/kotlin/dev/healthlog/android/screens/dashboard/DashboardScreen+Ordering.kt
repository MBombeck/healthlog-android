package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.summary
import dev.healthlog.android.screens.dashboard.tiles.RhythmEventsTileModel
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.RhythmEventsStore
import dev.healthlog.android.stores.noteReadingsAge
import dev.healthlog.android.stores.refreshMetricStates
import dev.healthlog.android.stores.synthesiseMissingTiles

fun rhythmEventsSummary(store: RhythmEventsStore): RhythmEventsTileModel.Summary? = RhythmEventsTileModel.summary(store.events)

/** Works out for every tile whether it has values, from the readings of the last weeks. */
suspend fun refreshTileStates(container: AppContainer) {
    val store = container.overview.dashboardStore
    // A tile the person switched on and the server left out gets its place here, or nobody would ask for its values.
    store.synthesiseMissingTiles(container.overview.dashboardLayoutStore.layout)
    store.refreshMetricStates(
        kinds = store.summary?.metrics?.map { it.kind } ?: MetricKind.entries,
        measurementsRepo = container.measurementsRepo,
        moodEntries = container.moodStore.entries,
    )
    store.noteReadingsAge(container.measurementsRepo)
}
