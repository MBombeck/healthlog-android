package dev.healthlog.android.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.SnapshotStateList
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.screens.cycle.CycleScreen
import dev.healthlog.android.screens.insights.InsightsMoodPage
import dev.healthlog.android.screens.mentalhealth.MentalHealthHistoryRoute
import dev.healthlog.android.screens.mentalhealth.MentalHealthInstrumentHistoryPage
import dev.healthlog.android.screens.mentalhealth.MentalWellbeingScreen
import dev.healthlog.android.screens.mood.MoodHistoryScreen
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.WellbeingRoute

/** Whether [WellbeingDestinations] has a page for it. */
fun isWellbeingRoute(route: Any): Boolean = route is WellbeingRoute || route is MentalHealthHistoryRoute

/** The pages of this module, for every stack that can hold one. */
@Composable
fun WellbeingDestinations(
    route: Any,
    container: AppContainer,
    path: SnapshotStateList<Any>,
    /** The self-checks of the person's own server, for one that keeps its questions to itself. */
    onFillInBrowser: () -> Unit,
) {
    val onBack = LocalDismiss.current
    when (route) {
        WellbeingRoute.cycle -> CycleScreen(container.cycleStore, container.settingsStore.unitPreferences, onBack)
        WellbeingRoute.mentalWellbeing -> MentalWellbeingScreen(container.mentalHealthStore, onBack, onOpenHistory = { path += it }, onFillInBrowser)
        is MentalHealthHistoryRoute -> MentalHealthInstrumentHistoryPage(route.instrument, container.mentalHealthStore, onBack)
        WellbeingRoute.mood ->
            InsightsMoodPage(container, onBack, onShowFullHistory = { path += WellbeingRoute.moodHistory }, onLogMood = { container.appRouter.requestMoodQuickEntry() })
        WellbeingRoute.moodHistory -> MoodHistoryScreen(container.moodStore, container.moodTagCatalogStore, onBack)
        else -> error("no page for $route")
    }
}
