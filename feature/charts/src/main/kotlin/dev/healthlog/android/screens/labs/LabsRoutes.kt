package dev.healthlog.android.screens.labs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.SnapshotStateList
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.labs.LabReferenceUnit
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.LabsStore
import dev.healthlog.android.stores.MarkerIndexEntry
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.labsStore

/** The page of a marker. The newest reading comes along, so the page is never blank for a marker the list shows. */
data class LabMarkerRoute(val entryID: String, val analyte: String, val biomarkerId: String?, val latest: LabResultDTO) {
    constructor(entry: MarkerIndexEntry) : this(entry.id, entry.analyte, entry.biomarkerId, entry.latest)
}

/** Every reading of a marker in the period that was chosen on its page. */
data class LabHistoryRoute(val title: String, val rows: List<LabResultDTO>, val reference: LabReferenceUnit) {
    /** As they are now: a corrected one shows its new value, a deleted one is gone. */
    fun liveRows(`in`: LabsStore): List<LabResultDTO> {
        val current = `in`.labs.associateBy { it.id }
        return rows.filter { it.id !in `in`.pendingRestoreIDs }.map { current[it.id] ?: it }
    }
}

/** One reading. iOS pushes the page where the row stands. */
data class LabResultRoute(val summary: LabResultDTO)

/** The markers of the person. */
data object LabCatalogRoute

fun isLabsRoute(route: Any): Boolean =
    route == MoreRoute.labs || route is LabMarkerRoute || route is LabHistoryRoute || route is LabResultRoute || route == LabCatalogRoute

/** The laboratory pages, on whichever stack they were opened. */
@Composable
fun LabsDestinations(
    route: Any,
    container: AppContainer,
    path: SnapshotStateList<Any>,
    /** Null for a kind whose page is not here: its row is not a link. */
    openRelated: (RelatedLink) -> (() -> Unit)?,
) {
    val back = { path.pop() }
    val store = container.labsStore
    when (route) {
        MoreRoute.labs -> LabsScreen(container, onBack = back, open = { path += it })
        LabCatalogRoute -> BiomarkerCatalogScreen(store, onBack = back)
        is LabMarkerRoute -> BiomarkerDetailScreen(
            store, route.analyte, store.biomarkers.firstOrNull { it.id == route.biomarkerId }, route.latest, onBack = back, open = { path += it },
        )
        is LabHistoryRoute -> BiomarkerHistoryScreen(route.title, store, route.reference, { route.liveRows(`in` = store) }, onBack = back)
        is LabResultRoute -> LabResultDetailScreen(store, route.summary, openRelated, onBack = back)
        else -> error("no page for $route")
    }
}
