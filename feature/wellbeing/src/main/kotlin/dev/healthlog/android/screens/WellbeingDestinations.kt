package dev.healthlog.android.screens

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.screens.cycle.CycleCalendarPage
import dev.healthlog.android.screens.cycle.CycleScreen
import dev.healthlog.android.screens.mentalhealth.MentalHealthHistoryRoute
import dev.healthlog.android.screens.mentalhealth.MentalHealthInstrumentHistoryPage
import dev.healthlog.android.screens.mentalhealth.MentalWellbeingScreen
import dev.healthlog.android.screens.mood.MoodHistoryScreen
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.WellbeingRoute
import dev.healthlog.android.util.absoluteString

/** Whether [WellbeingDestinations] has a page for it. */
fun isWellbeingRoute(route: Any): Boolean = route is WellbeingRoute || route is MentalHealthHistoryRoute

/** The pages of this module, for every stack that can hold one. The page of the mood stands in the pager of the insights. */
@Composable
fun WellbeingDestinations(
    route: Any,
    container: AppContainer,
    open: (Any) -> Unit,
    /** The self-checks of the person's own server, for one that keeps its questions to itself. */
    onFillInBrowser: () -> Unit,
) {
    val onBack = LocalDismiss.current
    when (route) {
        WellbeingRoute.cycle -> {
            val user = (container.authStore.phase as? AuthStore.Phase.Authenticated)?.user
            val calendarPage = user?.let { CycleCalendarPage.url(server = container.configuredServer.baseURL, access = it.accountAccess) }
            CycleScreen(container.cycleStore, container.settingsStore.unitPreferences, onBack, calendarPage?.absoluteString)
        }
        WellbeingRoute.mentalWellbeing -> MentalWellbeingScreen(container.mentalHealthStore, onBack, onOpenHistory = open, onFillInBrowser)
        is MentalHealthHistoryRoute -> MentalHealthInstrumentHistoryPage(route.instrument, container.mentalHealthStore, onBack)
        WellbeingRoute.moodHistory -> MoodHistoryScreen(container.moodStore, container.moodTagCatalogStore, onBack)
        else -> error("no page for $route")
    }
}
