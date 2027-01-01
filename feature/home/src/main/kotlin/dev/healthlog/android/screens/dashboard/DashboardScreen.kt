package dev.healthlog.android.screens.dashboard

import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.healthlog.android.components.MfaEnrollmentGraceCard
import dev.healthlog.android.components.SessionEndingNoticeCard
import dev.healthlog.android.components.UnsentEntriesNoticeCard
import dev.healthlog.android.designsystem.DashboardHeader
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLPageWidth
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.ReadingChanges
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.repositories.series
import dev.healthlog.android.repositories.summary
import dev.healthlog.android.screens.dashboard.sub.DashboardMetricsHost
import dev.healthlog.android.screens.dashboard.sub.DashboardMetricsLead
import dev.healthlog.android.screens.dashboard.sub.DashboardSyncFooterHost
import dev.healthlog.android.screens.dashboard.tiles.RhythmEventsTile
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.kindSupportsSeries
import dev.healthlog.android.stores.measurementRemindersStore
import dev.healthlog.android.stores.measurementsStore
import dev.healthlog.android.stores.refreshDoseStateIfStale
import dev.healthlog.android.stores.resetMetricStatesForRefresh
import dev.healthlog.android.stores.sessionEndingSoon
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HlFreshTask
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.Task
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The start page. The greeting, what is asked and the scores, the hints of the
 * day, then the tiles: one column. The stack around it and the undo at the foot
 * are the shell's.
 */
@Composable
fun DashboardScreen(
    container: AppContainer,
    doors: DashboardDoors,
    modifier: Modifier = Modifier,
    /** What the setup still wants, above the day: the way to the health data, the card of the setup, what keeps the data from coming. */
    notices: @Composable () -> Unit = {},
) {
    val area = container.overview
    val store = area.dashboardStore
    val scrollState = rememberScrollState()
    val tileStateFreshness = remember { LoadFreshness() }
    var showsIntakes by rememberSaveable { mutableStateOf(false) }
    /** Nowhere else on this page would it be said that the dose of a tap was not recorded. */
    var doseRefusal by remember { mutableStateOf<HLError?>(null) }
    var sessionEndsAt by remember { mutableStateOf<Instant?>(null) }
    val openDetail = { kind: MetricKind -> openDetail(kind, container) }

    LifecycleResumeEffect(container) {
        // A dose state that is too old rests until the server has answered.
        Task { container.medicationsStore.refreshDoseStateIfStale() }
        sessionEndsAt = container.authStore.sessionEndingSoon()
        area.dailyBriefingStore.surfaceAppeared()
        // Once a minute at most, unless something changed.
        Task {
            tileStateFreshness.run("foreground", within = 60.0) {
                refreshTileStates(container)
                LoadFreshness.arrived(store.error)
            }
        }
        onPauseOrDispose { area.dailyBriefingStore.surfaceDisappeared() }
    }
    TodayHomeDReads(container)
    HlFreshTask {
        DashboardScreen.load(container)
        // A first read that failed is asked again the next time, and at once when the network returns.
        DashboardScreen.hasArrived(container).also { if (it) tileStateFreshness.stamp("foreground") }
    }
    // The form for a value is a sheet over this page, so nobody comes back to it. iOS 1.8.0 shows the old figure until the next pull.
    OnChange(ReadingChanges.count) { _, _ ->
        Task {
            store.refresh()
            refreshTileStates(container)
        }
    }
    // A tile that was just put on the page works out its values at once.
    OnChange(area.dashboardLayoutStore.layout) { _, _ -> Task { refreshTileStates(container) } }

    HLNavigationPage(onBack = null, modifier = modifier) {
        HlErrorBannerOverlay(doseRefusal ?: store.error, retry = {
            doseRefusal = null
            Task {
                store.refresh(force = true)
                refreshTileStates(container)
            }
        }) {
            HlPullToRefresh({ DashboardScreen.refresh(container) }) {
                HLPage(Modifier.testTag("dashboard.page"), width = HLPageWidth.surface, scrollState = scrollState) {
                    DashboardHeader(container, onShowProfile = doors.openAccount, onOpenDiagnostics = doors.openHealthSync, scrollOffset = { scrollState.value })
                    notices()
                    MfaEnrollmentGraceCard(container.mfaEnrollmentGateStore, container.configuredServer.baseURL, container.defaults)
                    SessionEndingNoticeCard(sessionEndsAt, container.defaults) { container.authStore.logout() }
                    UnsentEntriesNoticeCard(container.outbox, onOpen = doors.openServerSync)
                    TodayTopHost(container, doors, onShowIntakes = { showsIntakes = true }, onDoseRefused = { doseRefusal = it })
                    // Only when the watch has reported some.
                    rhythmEventsSummary(area.rhythmEventsStore)?.let { RhythmEventsTile(it, onOpen = doors.openRhythmEvents) }
                    StoredValuesLine(store, isOnline = container.backendAvailability.isOnline)
                    DashboardMetricsLead(container, onShowIntakes = { showsIntakes = true })
                    DashboardMetricsHost(container, doors, onTap = openDetail)
                    DashboardSyncFooterHost(store)
                }
            }
        }
        Sheet(showsIntakes, { showsIntakes = false }) { AnstehendeEinnahmenSheet(container.medicationsStore, doors) }
    }
}

/** A tile leads to the page of its metric in the insights, the one place it stands at. What that page reads first is fetched on the way. */
private fun openDetail(kind: MetricKind, container: AppContainer) {
    container.appRouter.selectInsightsMetric(kind)
    val repository = container.measurementsRepo
    Task {
        // Only for the kinds the route knows; the rest would answer with a refusal.
        if (ChartDetailStore.kindSupportsSeries(kind)) launch { runCatching { repository.series(kind = kind, days = 30) } }
        launch { runCatching { repository.recent(kind = kind, limit = 400) } }
    }
}

object DashboardScreen {
    /** The first look: everything the page shows, side by side. What is here already is not asked for again. */
    suspend fun load(container: AppContainer) {
        val area = container.overview
        coroutineScope {
            // Asks the server only after a change or when the stored answer is old.
            launch { area.dashboardStore.load() }
            if (container.insightsStore.comprehensive == null) launch { container.insightsStore.load() }
            launch { area.dashboardLayoutStore.load() }
            if (area.healthScoreStore.score == null) launch { area.healthScoreStore.load() }
            if (container.bodyData.measurementsStore.recent.isEmpty()) launch { container.bodyData.measurementsStore.load() }
            launch { area.dailyBriefingStore.refreshIfStale() }
            if (container.moodStore.entries.isEmpty()) launch { container.moodStore.load() }
            if (container.medicationsStore.medications.isEmpty()) launch { container.medicationsStore.load() }
            if (container.bodyData.measurementRemindersStore.reminders.isEmpty()) launch { container.bodyData.measurementRemindersStore.load() }
            if (area.rhythmEventsStore.response == null) launch { area.rhythmEventsStore.load() }
            if (container.insightsTargetsStore.response == null) launch { container.insightsTargetsStore.load() }
        }
        refreshTileStates(container)
    }

    /** The pull on the page: the newest there is, the figures of the phone first. */
    suspend fun refresh(container: AppContainer) {
        val area = container.overview
        area.dashboardStore.resetMetricStatesForRefresh()
        // What the phone counted today has to be on the server before the page is read again. A long first import goes on by itself.
        container.healthSync?.let { sync ->
            val running = Task { sync.syncNow() }
            withTimeoutOrNull(healthSyncPatience) { running.join() }
        }
        coroutineScope {
            launch { area.dashboardStore.refresh(force = true) }
            launch { area.dashboardLayoutStore.refresh() }
            launch { container.insightsStore.load() }
            launch { container.insightsTargetsStore.refresh() }
            launch { area.healthScoreStore.refresh() }
            launch { container.bodyData.measurementsStore.load(force = true) }
            launch { area.dailyBriefingStore.load(force = true) }
            launch { container.moodStore.load() }
            launch { area.dailyDigestStore.refresh() }
        }
        refreshTileStates(container)
    }

    /** Whether every read brought something or an answer. */
    fun hasArrived(container: AppContainer): Boolean {
        val area = container.overview
        val measurements = container.bodyData.measurementsStore
        val reminders = container.bodyData.measurementRemindersStore
        return LoadFreshness.arrived(
            area.dashboardStore.error.takeIf { area.dashboardStore.summary == null },
            container.insightsStore.error.takeIf { container.insightsStore.comprehensive == null },
            area.healthScoreStore.error.takeIf { area.healthScoreStore.score == null },
            measurements.error.takeIf { measurements.recent.isEmpty() },
            container.moodStore.error.takeIf { container.moodStore.entries.isEmpty() },
            container.medicationsStore.error.takeIf { container.medicationsStore.medications.isEmpty() },
            reminders.error.takeIf { reminders.reminders.isEmpty() },
            area.rhythmEventsStore.error.takeIf { area.rhythmEventsStore.response == null },
            container.insightsTargetsStore.error.takeIf { container.insightsTargetsStore.response == null },
        )
    }

    private val healthSyncPatience = 5.seconds
}
// inlined: topBannerError, homeLoadArrived, dayColumn, dayCards: the store's error, hasArrived and the column of the page
// omitted: matchedGeometryNamespace, isShortWindow, showVorsorge, showSymptomEntry, showCustomize: the shell opens those pages, see DashboardDoors
// omitted: PushRelayRefusedActionSection, PushRelayDashboardSection: this app reminds by itself and has no push relay
// omitted: HealthKitNewReadTypesCard, newHealthTypes: Health Connect asks for all types on one page of the phone, its page in the settings shows what is missing
// omitted: RetiredCuffNoticeCard: no version of this app ever paired a monitor
// omitted: FeatureTipCard: the tips are a framework of Apple
// omitted: TodayScoreLink: opens a ring of the iOS widget
// omitted: layoutStore, TodayStack: the slots take them from the container
// omitted: DashboardCustomizationScreen, MeasurementRemindersScreen, SymptomQuickEntryPage: the shell opens them, see DashboardDoors
// omitted: HealthKitConnectBanner: the setup card asks for the health data, see SetupCardHost
// inlined: hlKeepsScrollPlace: rememberScrollState on the stack of the tab
// omitted: hlSignpostFirstPaint: a mark for Instruments
// inlined: hlShellCaptureItem: openCapture of the doors
