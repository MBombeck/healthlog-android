package dev.healthlog.android.screens.insights

import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLPageColumnsContent
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.HlPeriodBar
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ChartContext
import dev.healthlog.android.models.CoachReadStrip
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.repositories.BloodPressureTimeOfDayRepository
import dev.healthlog.android.repositories.ChartContextRepository
import dev.healthlog.android.repositories.CoachReadRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MetricInsightsRepository
import dev.healthlog.android.repositories.MetricStatusDTO
import dev.healthlog.android.repositories.average30Read
import dev.healthlog.android.screens.charts.BloodPressureTimeOfDayModel
import dev.healthlog.android.screens.charts.BloodPressureTimeOfDaySection
import dev.healthlog.android.screens.charts.ChartContextChoice
import dev.healthlog.android.screens.charts.FullscreenChartCover
import dev.healthlog.android.screens.charts.MetricChartMath
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.ChartDetailRange
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.InsightsStore
import dev.healthlog.android.stores.InsightsTargetsStore
import dev.healthlog.android.stores.SettingsStore
import dev.healthlog.android.stores.aiOnlineIntentPending
import dev.healthlog.android.stores.bmiTargetType
import dev.healthlog.android.stores.load
import dev.healthlog.android.stores.remoteAIEnabled
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HlFreshTask
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.observed
import java.time.Instant

/** What the page asks for. iOS takes it from the environment and from the container. */
class InsightsMetricServices(
    val settingsStore: SettingsStore,
    val insightsTargetsStore: InsightsTargetsStore,
    val insightsStore: InsightsStore,
    val metricInsightsRepo: MetricInsightsRepository,
    val chartContextRepo: ChartContextRepository,
    val coachReadRepo: CoachReadRepository,
    val bloodPressureTimeOfDayRepo: BloodPressureTimeOfDayRepository,
    val measurementsRepo: MeasurementsRepository,
    /** Whether the person chose the assistant on the server: agreed to it, or chose it and has still to agree. */
    val externalAIChosen: () -> Boolean = { false },
) {
    constructor(container: AppContainer) : this(
        settingsStore = container.settingsStore,
        insightsTargetsStore = container.insightsTargetsStore,
        insightsStore = container.insightsStore,
        metricInsightsRepo = container.metricInsightsRepo,
        chartContextRepo = container.chartContextRepo,
        coachReadRepo = container.coachReadRepo,
        bloodPressureTimeOfDayRepo = container.bloodPressureTimeOfDayRepo,
        externalAIChosen = { container.remoteAIEnabled || container.aiOnlineIntentPending },
        measurementsRepo = container.measurementsRepo,
    )
}

/** The `@State` of the page. It lives as long as the page is on the stack, so a page that comes back does not ask again. */
class InsightsMetricScreenState(
    val kind: MetricKind,
    val store: ChartDetailStore,
    val services: InsightsMetricServices,
    /** False leaves the assessment out: the server writes the one about the variability on the account's own measure, not on the other. */
    val readsAssessment: Boolean = true,
) {
    var assessment: MetricStatusDTO? by mutableStateOf(null)
    var assessmentLoading by mutableStateOf(false)

    /** The server never finished its text, or the read failed: then the page says how to try again. */
    var assessmentFailed by mutableStateOf(false)

    /** The server's mean of the last 30 days, for a card whose digest has none. The one of the blood pressure never needs it. */
    var serverAverage30: Double? by mutableStateOf(null)
    var coachRead: CoachReadStrip? by mutableStateOf(null)
    var chartContext: ChartContext? by mutableStateOf(null)
    var selectedDate: Instant? by mutableStateOf(null)
    var presentFullscreenChart by mutableStateOf(false)

    /** One more read of the targets when the one of this metric is missing from an answer that is already there. */
    internal var didRewarmTargets = false
    internal val foregroundFreshness = LoadFreshness()
    internal val timeOfDay = BloodPressureTimeOfDayModel(services.bloodPressureTimeOfDayRepo)
    private val ledgers = mutableMapOf<String, LoadFreshness>()

    /** One ledger for each read of the page. */
    internal fun freshness(of: String): LoadFreshness = ledgers.getOrPut(of) { LoadFreshness() }

    init {
        ChartContextChoice.refresh()
    }
}

/** What the page opens. A way that is null does not exist yet, and nothing on the page then points there. */
class InsightsMetricRoutes(
    val onBack: (() -> Unit)? = null,
    /** All readings of the metric. */
    val openMeasurements: (() -> Unit)? = null,
    /** The page behind a mark of the chart: a medication or an illness. */
    val openRecord: (RelatedLink) -> (() -> Unit)? = { null },
    /** The readings are still a page of the server; the row says so with its sign. */
    val measurementsOpenOutside: Boolean = false,
)

/**
 * The page of one metric: the latest reading, the 30 days, the assessment, the
 * key figures, the chart and what belongs to it. Every block that has nothing
 * to say is not there, so a metric with few readings is a heading and a chart.
 */
@Composable
fun InsightsMetricScreen(state: InsightsMetricScreenState, routes: InsightsMetricRoutes = InsightsMetricRoutes()) {
    val store = state.store
    val units = state.services.settingsStore.unitPreferences
    state.loads()
    HLNavigationPage(onBack = routes.onBack) {
        HlPeriodBar(ChartDetailRange.entries, store.range, { store.range = it }, label = localizedString("Time range")) {
            HlErrorBannerOverlay(store.error, retry = { Task { store.load() } }) {
                HlPullToRefresh(
                    action = {
                        store.load()
                        state.loadAssessment()
                        state.loadChartContext()
                    },
                ) {
                    HLPage(scrollState = rememberScrollState()) {
                        state.metricHeader()
                        // Without a reading, a status, an assessment or statistics the pair is not there at all.
                        if (state.hasReadingColumn || state.hasStatisticsColumn) {
                            HLPageColumnsContent(
                                InsightsMetricColumns.columns(leading = state.hasReadingColumn, trailing = state.hasStatisticsColumn),
                                primary = { state.readingColumn() },
                                secondary = { state.statisticsColumn() },
                            )
                        }
                        state.chartBlock(routes)
                        InsightsChartExtras(state.kind, store)
                        BloodPressureTimeOfDaySection(state.kind, days = store.range.rawValue, units = units, model = state.timeOfDay)
                        val correlation = state.correlationPanel
                        if (correlation != null || routes.openMeasurements != null) {
                            HLPageColumnsContent(
                                InsightsMetricColumns.columns(leading = correlation != null, trailing = routes.openMeasurements != null),
                                primary = { state.correlationBlock(correlation) },
                                secondary = { state.linksColumn(routes) },
                            )
                        }
                    }
                }
            }
        }
    }
    Sheet(state.presentFullscreenChart, { state.presentFullscreenChart = false }) {
        FullscreenChartCover(state.kind, store, units, state.selectedDate, { state.selectedDate = it }, state.chartContext)
    }
}

/** Every read of the page, each once per metric and period and not again because the page came back on screen. */
@Composable
private fun InsightsMetricScreenState.loads() {
    InsightsMetricLoadTask(store, freshness("series"))
    HlFreshTask(AssessmentLoadKey(kind, services.externalAIChosen()), freshness("assessment")) {
        loadAssessment()
        // A failed read does not count as one.
        if (assessmentFailed) return@HlFreshTask false
        foregroundFreshness.stamp("assessment")
        true
    }
    InsightsForegroundReload {
        // A text that stands has nothing to wait for.
        if (assessment != null && assessment?.isPreparing != true && !assessmentFailed) return@InsightsForegroundReload
        foregroundFreshness.run("assessment") {
            loadAssessment()
            !assessmentFailed
        }
    }
    // The target of the metric. When it is missing from an answer that is there, it is asked for once more.
    HlFreshTask(kind, freshness("targets")) {
        // The body mass index reads its value from its row of the targets.
        val type = MetricChartMath.targetType(kind) ?: bmiTargetType.takeIf { kind == MetricKind.bmi } ?: return@HlFreshTask true
        val targets = services.insightsTargetsStore
        when {
            targets.response == null -> targets.load()
            targets.target(forType = type) == null && !didRewarmTargets -> {
                didRewarmTargets = true
                targets.loadIfAged()
            }
            else -> return@HlFreshTask true
        }
        LoadFreshness.arrived(targets.error)
    }
    // iOS loads the digest with the overview. Here the page asks for it, from the row its own summary filled.
    HlFreshTask(kind, freshness("digest")) {
        services.insightsStore.load()
        LoadFreshness.arrived(services.insightsStore.error)
    }
    HlFreshTask(kind, freshness("average30")) {
        try {
            serverAverage30 = services.measurementsRepo.average30Read(kind)
            true
        } catch (failure: HLError) {
            serverAverage30 = null
            LoadFreshness.arrived(despite = failure)
        }
    }
    HlFreshTask(kind, freshness("coachRead")) { loadCoachRead() }
    HlFreshTask(ChartContextLoadKey(kind, open = drawsChartContext(kind, ServerFeatureKeys.observed.value)), freshness("context")) { loadChartContext() }
}

/** Another metric or another choice of the assistant asks again. */
private data class AssessmentLoadKey(val kind: MetricKind, val remoteAIEnabled: Boolean)

/** A page of its own, kept while it is composed. A page that can be covered hands its state in. */
@Composable
fun rememberInsightsMetricScreenState(kind: MetricKind, container: AppContainer): InsightsMetricScreenState =
    remember(kind, container) { InsightsMetricScreenState(kind, container.makeChartDetailStore(kind), InsightsMetricServices(container)) }

// omitted: ecgStore, router, inPager, scrollPosition, renderCounter: the pager and the tabs of the Insights package
// omitted: presentAskCoach, coachSeedOverride, coachScopeOverride, coachZoom: the coach, with its package; the page has no button for it
// omitted: presentTargetEditor, InsightsTargetBandEditorSheet: the editor of the target range, with the package of the readings; the page has no button for it
// omitted: matchedNamespace, fullscreenZoomNamespace, zoomSourceID, hlZoomTransition: the cover is a window of its own and rises from below
// inlined: rangeBinding, scrollBody, serverFeatureKeys, appContainer: InsightsMetricScreen and loads() above
// inlined: haptic: the period bar ticks with a new period and the scrub with each reading, see HLFloatingPeriodControl and HLChartScrubber; iOS says both here
// inlined: fullScreenCover, sheet 1 of 2, ErrorBanner, hlReserveErrorBannerSpace: the cover is the Sheet above with the size Cover, the missing sheets are those of the coach and of the target editor, HlErrorBannerOverlay draws the banner
// omitted: sleepDebtDevice: the device whose sleep debt the page of the sleep shows, with that page
// omitted: DeviceRecoveryCard: the card of a maker's score, with the page of that score
