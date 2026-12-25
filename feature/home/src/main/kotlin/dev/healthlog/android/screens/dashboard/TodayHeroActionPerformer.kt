package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.screens.dashboard.tiles.VorsorgeNextDue
import dev.healthlog.android.screens.insights.InsightsSpecialPage
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.SettingsIntegrationRoute
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.measurementRemindersStore
import dev.healthlog.android.stores.openSettings
import dev.healthlog.android.util.Task

/** Goes where a [TodayHeroActionRoute] leads. One for the hints and for the asks, so the same intent opens the same place. */
class TodayHeroActionPerformer(private val container: AppContainer, private val doors: DashboardDoors, private val onShowIntakes: () -> Unit) {
    private val router get() = container.appRouter

    /** @param railKind the raw kind of the row the action stands on; it decides where `checkup.view` leads */
    fun perform(route: TodayHeroActionRoute, railKind: String) {
        val store = container.overview.dailyDigestStore
        when (route) {
            is TodayHeroActionRoute.CoachKeep -> Task { store.coachCheckinKeep(route.planId) }
            is TodayHeroActionRoute.CoachLetGo -> Task { store.coachCheckinLetGo(route.planId) }
            TodayHeroActionRoute.Coach -> router.requestCoach()
            TodayHeroActionRoute.Intakes -> onShowIntakes()
            TodayHeroActionRoute.Integrations -> router.openSettings(SettingsRoute.integrations)
            TodayHeroActionRoute.AppleHealthSettings -> router.openSettings(SettingsRoute.appleHealthDetail)
            is TodayHeroActionRoute.Integration -> {
                router.openSettings(SettingsRoute.integrations)
                router.morePath += SettingsIntegrationRoute(route.route)
            }
            TodayHeroActionRoute.CheckupFrontDoor -> openVorsorge(railKind)
            TodayHeroActionRoute.CheckupsList -> doors.openCheckups(null)
            is TodayHeroActionRoute.Visit -> doors.openCheckups(route.id)
            TodayHeroActionRoute.InsightsOverview -> router.requestInsightsOverview()
            is TodayHeroActionRoute.Insights ->
                // The browser still has the workouts.
                if (route.slug == InsightsSpecialPage.workouts.slug) doors.openWeb("/insights/${route.slug}") else router.openInsights(route.slug)
            TodayHeroActionRoute.None -> Unit
        }
    }

    /** "Take me straight to doing it": the reading or the questionnaire of the reminder that is due, else the list. */
    private fun openVorsorge(railKind: String) {
        val due = VorsorgeNextDue.frontDoorReminder(forRailKind = railKind, reminders = container.measurementRemindersStore.reminders)
        val kind = VorsorgeNextDue.prefillKind(forServerType = due?.measurementType)
        when {
            due == null -> doors.openCheckups(null)
            due.measurementType in screeningTypes -> doors.openMentalWellbeingCheckIn()
            kind != null -> router.requestMeasure(prefill = kind)
            else -> doors.openCheckups(null)
        }
    }

    private companion object {
        /** From `MeasurementReminderType.isMentalHealthScreening`: scores the server works out, answered in a questionnaire and never typed in. */
        val screeningTypes = setOf("PHQ9_SCORE", "GAD7_SCORE", "WHO5_SCORE", "SCI_SCORE")
    }
}
// inlined: openIntegrations: inside perform
// inlined: VorsorgeCard.primaryAction: openVorsorge
// inlined: onOpenVorsorge, remindersStore: openCheckups of the doors and the store of the container
// inlined: retryCard, HLCard, HLButton, hlText, HLSpace.sm 0 of 1, role rowTitle 0 of 1: TodayHeroCard.RetryCard
