package dev.healthlog.android.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalUriHandler
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.EcgRecordingDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.screens.HealthRecordRoutes
import dev.healthlog.android.screens.WellbeingDestinations
import dev.healthlog.android.screens.coach.CoachLaunch
import dev.healthlog.android.screens.insights.CorrelationPair
import dev.healthlog.android.screens.insights.CorrelationsPanel
import dev.healthlog.android.screens.insights.InsightsContainerScreen
import dev.healthlog.android.screens.insights.InsightsDoors
import dev.healthlog.android.screens.insights.InsightsMedicationsPage
import dev.healthlog.android.screens.insights.InsightsMetricRoutes
import dev.healthlog.android.screens.insights.InsightsMetricScreen
import dev.healthlog.android.screens.insights.InsightsMetricScreenState
import dev.healthlog.android.screens.insights.InsightsMetricServices
import dev.healthlog.android.screens.insights.InsightsMoodPage
import dev.healthlog.android.screens.insights.InsightsPageRoute
import dev.healthlog.android.screens.insights.InsightsScoreCardDetail
import dev.healthlog.android.screens.insights.InsightsSpecialPage
import dev.healthlog.android.screens.insights.sub.EcgDetailScreen
import dev.healthlog.android.screens.insights.sub.InsightsEcgPage
import dev.healthlog.android.screens.insights.sub.InsightsScoreDetailRoute
import dev.healthlog.android.screens.insights.sub.InsightsSpecialPageInfo
import dev.healthlog.android.screens.insights.sub.InsightsWorkoutsPage
import dev.healthlog.android.screens.insights.sub.SleepHypnogramScreen
import dev.healthlog.android.screens.insights.sub.SleepHypnogramServices
import dev.healthlog.android.screens.insights.sub.SleepNightSource
import dev.healthlog.android.screens.settings.WebArea
import dev.healthlog.android.screens.settings.open
import dev.healthlog.android.screens.settings.sub.SettingsHealthScoreScreen
import dev.healthlog.android.screens.workouts.WorkoutRoute
import dev.healthlog.android.services.AIMode
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AppRouter
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.EcgStore
import dev.healthlog.android.stores.InsightsRoute
import dev.healthlog.android.stores.MeasurementListRoute
import dev.healthlog.android.stores.MedicationDetailRoute
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.WellbeingRoute
import dev.healthlog.android.stores.aiMode
import dev.healthlog.android.stores.load
import dev.healthlog.android.stores.openSettings
import dev.healthlog.android.stores.openShareWithDoctor
import dev.healthlog.android.stores.workoutsStore

/** The insights with what they show from other modules. iOS takes these ways from the environment. */
@Composable
internal fun InsightsTab(container: AppContainer, record: HealthRecordRoutes, logMeasurement: (MetricKind?) -> Unit) {
    val router = container.appRouter
    val path = router.insightsPath
    val askCoach = askCoach(container)
    InsightsContainerScreen(
        container,
        insightsDoors(container),
        routes = { kind -> metricRoutes(kind, container, path, record, logMeasurement) },
        specialPage = { page ->
            when (page) {
                InsightsSpecialPage.mood -> {
                    val panel = correlation(container, CorrelationPair.moodBp)
                    InsightsMoodPage(
                        container, onBack = null, onShowFullHistory = { path += WellbeingRoute.moodHistory }, onLogMood = { router.requestMoodQuickEntry() },
                        onCustomize = { path += SettingsRoute.insightsCustomization },
                        correlation = panel?.let { { CorrelationsPanel(it, askCoach) } }, onAskCoach = askCoach, info = InsightsSpecialPageInfo.mood(showsCorrelation = panel != null),
                    )
                }
                InsightsSpecialPage.medications -> {
                    val panel = correlation(container, CorrelationPair.bpMedication)
                    InsightsMedicationsPage(
                        container, onOpen = { path += MedicationDetailRoute(it.id) }, onAdd = { router.selectedTab = AppRouter.TabIdentifier.meds },
                        info = InsightsSpecialPageInfo.medications(showsCorrelation = panel != null), correlation = panel?.let { { CorrelationsPanel(it, askCoach) } }, onAskCoach = askCoach,
                    )
                }
                InsightsSpecialPage.ecg -> InsightsEcgPage(container.overview.ecgStore, open = { path += InsightsPageRoute.EcgRecording(it.id) })
                InsightsSpecialPage.workouts ->
                    InsightsWorkoutsPage(container.workoutsStore, openWorkout = { path += WorkoutRoute(it) }, syncHealthData = container.healthSync?.let { it::syncNow })
            }
        },
    )
}

/** The pages behind the insights, on whichever stack one of them was opened. */
@Composable
internal fun InsightsDestinations(route: InsightsPageRoute, container: AppContainer, path: SnapshotStateList<Any>, record: HealthRecordRoutes, logMeasurement: (MetricKind?) -> Unit) {
    val back: () -> Unit = { path.pop() }
    val ecg = container.overview.ecgStore
    when (route) {
        InsightsPageRoute.Ecg -> InsightsEcgPage(ecg, open = { path += InsightsPageRoute.EcgRecording(it.id) }, onBack = back)
        is InsightsPageRoute.EcgRecording -> EcgRecordingPage(route.id, ecg, back)
        is InsightsPageRoute.OtherHRVMeasure -> MetricPage(route.kind, container, path, record, logMeasurement, readsAssessment = false)
        is InsightsPageRoute.SleepNight -> {
            val nights = container.overview.sleepNightRepo
            SleepHypnogramScreen(
                route.dateKey,
                remember(nights) { SleepHypnogramServices(SleepNightSource(nights), nights::rate, activeRecord = { (container.authStore.phase as? AuthStore.Phase.Authenticated)?.user?.accountAccess?.active }) },
                container.settingsStore.unitPreferences, back,
            )
        }
    }
}

/** The stack keeps the id; after a restart the list has to come first. */
@Composable
private fun EcgRecordingPage(id: String, store: EcgStore, onBack: () -> Unit) {
    // Once open the page stays, whatever happens to the list behind it.
    var found: EcgRecordingDTO? by remember(id) { mutableStateOf(null) }
    if (found == null) found = store.recordings.firstOrNull { it.id == id }
    val recording = found
    if (recording != null) return EcgDetailScreen(recording, store, onBack)
    LaunchedEffect(id) {
        store.load()
        // The recording is gone.
        if (store.list != null && store.recordings.none { it.id == id }) onBack()
    }
    HLNavigationPage(onBack) { HLPage { HLSkeleton() } }
}

/** A metric on a stack: from the settings, a medication or a list of values. In the insights it stands in the pager. */
@Composable
internal fun MetricPage(
    kind: MetricKind, container: AppContainer, path: SnapshotStateList<Any>, record: HealthRecordRoutes, logMeasurement: (MetricKind?) -> Unit, readsAssessment: Boolean = true,
) {
    val state = rememberPageStore("metric") { InsightsMetricScreenState(kind, container.makeChartDetailStore(kind), InsightsMetricServices(container), readsAssessment) }
    InsightsMetricScreen(state, metricRoutes(kind, container, path, record, logMeasurement, onBack = { path.pop() }))
}

@Composable
private fun metricRoutes(
    kind: MetricKind, container: AppContainer, path: SnapshotStateList<Any>, record: HealthRecordRoutes, logMeasurement: (MetricKind?) -> Unit, onBack: (() -> Unit)? = null,
): InsightsMetricRoutes {
    return InsightsMetricRoutes(
        onBack = onBack,
        openMeasurements = { path += MeasurementListRoute(kind) },
        openRecord = { link ->
            when (link.kind) {
                RelatedLink.Kind.medication -> { { path += MedicationDetailRoute(link.recordID) } }
                RelatedLink.Kind.conditionEpisode, RelatedLink.Kind.document -> record.openRelated(link, container, path)
                // The chart and the lab value under it lead nowhere else.
                else -> null
            }
        },
        openPage = { path += it },
        logReading = { logMeasurement(kind) },
        openReport = { container.appRouter.openShareWithDoctor() }.takeIf { container.moduleGate.isEnabled(ModuleKey.doctorReport) },
        askCoach = askCoach(container),
    )
}

/** Null without enough days for a cloud. */
private fun correlation(container: AppContainer, pair: CorrelationPair): CorrelationsPanel? =
    container.insightsStore.digest?.let { CorrelationsPanel(it, container.settingsStore.unitPreferences, setOf(pair)) }?.takeIf { it.hasAnyCard }

@Composable
internal fun insightsDoors(container: AppContainer): InsightsDoors {
    val router = container.appRouter
    val askCoach = askCoach(container)
    // From the page of a score on the start page too: the pages behind it stand on the stack of the insights.
    val push = { route: Any ->
        router.selectedTab = AppRouter.TabIdentifier.insights
        router.insightsPath += route
    }
    return InsightsDoors(
        openMetric = { router.selectInsightsMetric(it) },
        openMood = { router.selectInsightsSpecial(InsightsSpecialPage.mood) },
        openCycle = { push(WellbeingRoute.cycle) },
        openTimeline = { push(InsightsRoute.timeline) },
        mentalWellbeing = { MentalWellbeingInSheet(WellbeingRoute.mentalWellbeing, container) },
        healthScoreSettings = { SettingsHealthScoreScreen(container, LocalDismiss.current) },
        openCustomization = { push(SettingsRoute.insightsCustomization) },
        openLabs = {
            router.selectedTab = AppRouter.TabIdentifier.more
            router.morePath.clear()
            router.morePath += MoreRoute.labs
        },
        askCoach = askCoach?.let { ask -> { ask(CoachLaunch()) } },
    )
}

/** The self-checks and their history as pages of the sheet they were opened in. */
@Composable
private fun MentalWellbeingInSheet(route: Any, container: AppContainer) {
    val openURL = LocalUriHandler.current
    val sheet = LocalHlSheetStack.current
    WellbeingDestinations(
        route, container, open = { next -> sheet?.pushPage { MentalWellbeingInSheet(next, container) } },
        onFillInBrowser = { openURL.open(WebArea.mentalWellbeing, container.configuredServer) },
    )
}

/** Opens the sheet of the coach, which the shell has. */
internal val LocalAskCoach = staticCompositionLocalOf<(CoachLaunch) -> Unit> { {} }

/** Null while the coach is held back, and then no page offers it. */
@Composable
private fun askCoach(container: AppContainer): ((CoachLaunch) -> Unit)? =
    LocalAskCoach.current.takeIf { container.aiMode != AIMode.none && container.overview.offersCoach }
/** The page of a score over the start page, as on iOS a sheet. */
@Composable
internal fun ScoreSheet(detail: InsightsScoreCardDetail?, container: AppContainer, onDismiss: () -> Unit) {
    val doors = insightsDoors(container)
    Sheet(detail, onDismiss = onDismiss) { InsightsScoreDetailRoute(it, container, doors) }
}
