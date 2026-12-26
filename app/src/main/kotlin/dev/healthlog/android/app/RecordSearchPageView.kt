package dev.healthlog.android.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.UriHandler
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.screens.HealthRecordRoutes
import dev.healthlog.android.screens.imaging.ImagingExamRoute
import dev.healthlog.android.screens.labs.BiomarkerDetailScreen
import dev.healthlog.android.screens.settings.WebArea
import dev.healthlog.android.screens.settings.open
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.LabsStore
import dev.healthlog.android.stores.MeasurementsRoute
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.RecordSearchPage
import dev.healthlog.android.stores.WellbeingRoute
import dev.healthlog.android.stores.labsStore
import dev.healthlog.android.stores.markerIndex

/** Puts the page of a hit on the stack of the search. What this app does not have yet opens in the browser. */
internal class RecordSearchPageView(
    private val container: AppContainer,
    private val path: SnapshotStateList<Any>,
    private val related: HealthRecordRoutes,
    private val openURL: UriHandler,
) {
    fun open(page: RecordSearchPage) {
        when (page) {
            is RecordSearchPage.Record -> related.openRelated(page.link, container, path)?.invoke() ?: open(fallback(page.link.kind))
            is RecordSearchPage.LabMarker -> path += PushedPage { RecordSearchMarkerPage(container.labsStore, page.id, page.name, onBack = { path.pop() }, open = { path += it }) }
            is RecordSearchPage.ImagingExam -> path += ImagingExamRoute(page.id)
            is RecordSearchPage.Workout -> openURL.open(WebArea.workouts, container.configuredServer)
            RecordSearchPage.MoodHistory -> path += WellbeingRoute.moodHistory
            is RecordSearchPage.Area -> open(page.place)
        }
    }

    private fun open(place: RecordSearchPage.Place) {
        path += when (place) {
            RecordSearchPage.Place.checkups -> return openURL.open(WebArea.checkups, container.configuredServer)
            RecordSearchPage.Place.visits -> return openURL.open(WebArea.visits, container.configuredServer)
            RecordSearchPage.Place.documents -> return openURL.open(WebArea.documents, container.configuredServer)
            RecordSearchPage.Place.illness -> MoreRoute.illness
            RecordSearchPage.Place.vaccinations -> MoreRoute.vaccinations
            RecordSearchPage.Place.labs -> MoreRoute.labs
            RecordSearchPage.Place.imaging -> MoreRoute.imaging
            RecordSearchPage.Place.seizures -> MoreRoute.seizures
            RecordSearchPage.Place.timeline -> MoreRoute.timeline
            RecordSearchPage.Place.measurements -> MeasurementsRoute.picker
            RecordSearchPage.Place.cycle -> WellbeingRoute.cycle
            RecordSearchPage.Place.mentalWellbeing -> WellbeingRoute.mentalWellbeing
        }
    }

    companion object {
        /** The area of a record that has no page of its own here. */
        fun fallback(kind: RelatedLink.Kind): RecordSearchPage.Place = when (kind) {
            RelatedLink.Kind.vaccination -> RecordSearchPage.Place.vaccinations
            RelatedLink.Kind.document -> RecordSearchPage.Place.documents
            RelatedLink.Kind.conditionEpisode -> RecordSearchPage.Place.illness
            RelatedLink.Kind.labResult -> RecordSearchPage.Place.labs
            RelatedLink.Kind.encounter, RelatedLink.Kind.medication -> RecordSearchPage.Place.visits
        }
    }
}

/** The page of a lab marker, found by its id in the catalogue or by the name on the report. Waits for the values when nobody has read them yet. */
@Composable
private fun RecordSearchMarkerPage(store: LabsStore, markerID: String?, name: String, onBack: () -> Unit, open: (Any) -> Unit) {
    var isReady by rememberSaveable { mutableStateOf(false) }
    val entry = if (markerID != null) store.markerIndex.firstOrNull { it.biomarkerId == markerID } else store.markerIndex.firstOrNull { it.analyte.equals(name, ignoreCase = true) }
    LaunchedEffect(store) {
        if (entry == null) store.load()
        isReady = true
    }
    if (entry == null && !isReady) {
        HLNavigationPage(onBack, title = name) { Box(Modifier.fillMaxSize(), Alignment.Center) { HLInlineProgress() } }
        return
    }
    val id = entry?.biomarkerId ?: markerID
    BiomarkerDetailScreen(store, entry?.analyte ?: name, store.biomarkers.firstOrNull { it.id == id }, entry?.latest, onBack, open)
}

// omitted: RecordSearchWorkoutPage, load: the workouts of this app are on the web until their pages are here
// inlined: RelatedRecordDestination, ImagingExamDetailScreen, MoodHistoryScreen, SidebarDestinationScreen: the destinations of the shell, reached by their routes
