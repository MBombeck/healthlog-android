package dev.healthlog.android.screens.insights

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLStatGrid
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.PinToHomeContextMenu
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.month
import dev.healthlog.android.designsystem.range
import dev.healthlog.android.models.EcgRecordingDTO
import dev.healthlog.android.models.InsightsTargetsResponseDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.SeriesStats
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.ThresholdMetric
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.models.TrendSentiment
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayDelta
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.shortDisplayName
import dev.healthlog.android.repositories.average30
import dev.healthlog.android.repositories.series
import dev.healthlog.android.repositories.summary
import dev.healthlog.android.screens.charts.ChartCard
import dev.healthlog.android.screens.charts.HeroStrip
import dev.healthlog.android.screens.charts.MetricChartMath
import dev.healthlog.android.screens.charts.MetricPeriodSummary
import dev.healthlog.android.screens.charts.StatsRow
import dev.healthlog.android.screens.coach.CoachLaunch
import dev.healthlog.android.screens.dashboard.displayName
import dev.healthlog.android.screens.insights.sub.DeviceRecoveryPresentation
import dev.healthlog.android.screens.insights.sub.EcgPresentation
import dev.healthlog.android.screens.insights.sub.InsightsTargetBandEditorSheet
import dev.healthlog.android.screens.insights.sub.IntradayPulseBlock
import dev.healthlog.android.screens.insights.sub.IntradayVitalBlock
import dev.healthlog.android.screens.insights.sub.SameTimeBaselineBlock
import dev.healthlog.android.screens.insights.sub.SleepInsightsBlock
import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.services.ai.CoachLaunchScope
import dev.healthlog.android.services.ai.coachScopeSource
import dev.healthlog.android.stores.ChartDetailRange
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.RangeChange
import dev.healthlog.android.stores.activePartOfDay
import dev.healthlog.android.stores.bmiTargetType
import dev.healthlog.android.stores.chartPoints
import dev.healthlog.android.stores.load
import dev.healthlog.android.stores.partOfDayCaption
import dev.healthlog.android.stores.rangeChange
import dev.healthlog.android.stores.trend
import dev.healthlog.android.stores.userThresholdsStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.observed
import kotlinx.serialization.json.put

// MARK: - Header

/** The score of a device carries the name its maker gives it. */
private val InsightsMetricScreenState.vendorTitle: String?
    get() = DeviceRecoveryPresentation.pageTitle(kind, latestSource = store.latestRawMeasurement?.source)

/** The name of the metric and its actions, as on every tab. The line shows the short form, a screen reader the full one. */
@Composable
internal fun InsightsMetricScreenState.metricHeader(routes: InsightsMetricRoutes) {
    val actions = buildList {
        add(
            HLTabHeaderAction.info(
                InsightsMetricInfo.content(kind, showsCorrelation = correlationPanel != null, sleepDebtDevice = sleepDebtDevice),
                identifier = "insights.metric.info.${kind.rawValue}",
            ),
        )
        if (canEditTargetBand) {
            add(
                HLTabHeaderAction.settings(
                    localizedString("Adjust target range"), identifier = "insights.metric.targetEdit.${kind.rawValue}", isSelected = presentTargetEditor,
                ) { presentTargetEditor = true },
            )
        }
        routes.askCoach?.let { ask ->
            add(
                HLTabHeaderAction.coach(identifier = "insights.metric.coach.${kind.rawValue}") {
                    ask(CoachLaunch(localized("What does my %@ trend tell me?", kind.displayName), kind.coachScopeSource?.let { CoachLaunchScope(it) }))
                },
            )
        }
    }
    HLTabHeader(
        vendorTitle ?: kind.shortDisplayName,
        titleIdentifier = "insights.page.header.title.${kind.rawValue}",
        titleAccessibilityLabel = vendorTitle ?: kind.displayName,
        actions = HLTabHeaderActions(actions),
    )
}
// inlined: pageTitle, pageHeading, metricHeaderActions: vendorTitle and metricHeader

// MARK: - Target range

/** The row of the targets that belongs to this metric. */
private val InsightsMetricScreenState.targetItem: InsightsTargetsResponseDTO.TargetItem?
    get() = MetricChartMath.targetType(kind)?.let { services.insightsTargetsStore.target(forType = it) }

private val InsightsMetricScreenState.editableTargetMetrics: List<ThresholdMetric>
    get() = targetItem?.let { InsightsTargetBandEditorSheet.editableMetrics(it.type) }.orEmpty()

internal val InsightsMetricScreenState.canEditTargetBand: Boolean
    get() = services.container != null && targetItem?.range != null && editableTargetMetrics.isNotEmpty()

/** The 30 days beside each range someone sets. */
private val InsightsMetricScreenState.editorCurrentValues: Map<ThresholdMetric, Double>
    get() = buildMap {
        for (metric in editableTargetMetrics) {
            val value = if (metric == ThresholdMetric.bloodPressureDia) services.insightsTargetsStore.response?.bpDiastolic?.average30 else targetItem?.average30
            if (value != null) put(metric, value)
        }
    }

@Composable
internal fun InsightsMetricScreenState.targetEditor() {
    val container = services.container ?: return
    Sheet(presentTargetEditor, {
        presentTargetEditor = false
        // The bar and the card read the range again.
        Task { services.insightsTargetsStore.refresh() }
    }) {
        InsightsTargetBandEditorSheet(editableTargetMetrics, kind.displayName, container.userThresholdsStore, services.settingsStore.unitPreferences, editorCurrentValues)
    }
}

// MARK: - 30-day average

@Composable
internal fun InsightsMetricScreenState.statusBlock() {
    val descriptor = statusDescriptor
    if (!descriptor.hasAnyContent) return
    val container = services.container ?: return InsightsMetricStatusCard(descriptor)
    PinToHomeContextMenu(kind, container.overview.dashboardLayoutStore, container.undoCoordinator) { InsightsMetricStatusCard(descriptor) }
}

internal val InsightsMetricScreenState.hasStatusCard: Boolean
    get() = statusDescriptor.hasAnyContent

private val InsightsMetricScreenState.statusDescriptor: InsightsMetricStatusCard.Descriptor
    get() = InsightsMetricStatusDescriptor.build(
        kind,
        digest = services.insightsStore.digest,
        target = if (kind == MetricKind.bmi) services.insightsTargetsStore.target(forType = bmiTargetType) else targetItem,
        sparklineValues = store.chartPoints.map { it.value },
        units = store.effectiveUnits(services.settingsStore.unitPreferences),
        serverAverage30 = serverAverage30,
        nights30 = if (kind == MetricKind.sleep) sleepNights30 else null,
    )

/** The hours of each night, once the series reaches back far enough. */
private val InsightsMetricScreenState.sleepNights30: List<Double>?
    get() {
        if (store.range.rawValue < ChartDetailRange.month.rawValue) return null
        val since = HLClock.now().addingTimeInterval(-30.0 * 86_400)
        return store.series?.points.orEmpty().filter { it.at >= since }.map { it.value }
    }
// inlined: pinToHomeContextMenu: PinToHomeContextMenu around the card
// inlined: statusTargetItem: statusDescriptor above

// MARK: - Blood pressure stats

/** Systolic over diastolic, each under its heading. */
internal fun InsightsMetricScreenState.bloodPressureStatsSection(title: String, stats: SeriesStats?, median: Double?, units: UnitPreferences) =
    HLStatGrid.Section(StatsRow(stats, median, store.displayUnit(units), kind, units).cells, title)

// MARK: - Correlation

/** The comparison this metric owns. */
private val InsightsMetricScreenState.correlationPairs: Set<CorrelationPair>
    get() = when (kind) {
        MetricKind.bloodPressure -> setOf(CorrelationPair.weightBp)
        MetricKind.pulse -> setOf(CorrelationPair.moodPulse)
        MetricKind.weight -> setOf(CorrelationPair.moodWeight)
        else -> emptySet()
    }

/** Null without a pair or without enough days for one. The (i) asks too: it explains the card only when it is there. */
internal val InsightsMetricScreenState.correlationPanel: CorrelationsPanel?
    get() {
        val pairs = correlationPairs
        val digest = services.insightsStore.digest
        if (pairs.isEmpty() || digest == null) return null
        return CorrelationsPanel(digest, services.settingsStore.unitPreferences, pairs).takeIf { it.hasAnyCard }
    }

@Composable
internal fun InsightsMetricScreenState.correlationBlock(panel: CorrelationsPanel?, askCoach: ((CoachLaunch) -> Unit)?) {
    if (panel == null) return
    HLSectionHeader(localizedString("Relationships"), rank = HLSectionRank.area)
    CorrelationsPanel(panel, askCoach)
}
// inlined: askCoachSheet, pageLaunch, metricSeed: metricHeader

// MARK: - Last measurement

@Composable
internal fun InsightsMetricScreenState.lastMeasurementBlock() {
    if (store.latestPoint == null) return
    HLSectionHeader(localizedString("Last measurement"), rank = HLSectionRank.area)
    HeroStrip(store, services.settingsStore.unitPreferences)
}

// MARK: - Sleep

/** The way to the stages of the last night. */
@Composable
internal fun InsightsMetricScreenState.sleepHypnogramRow(routes: InsightsMetricRoutes) {
    val open = routes.openPage ?: return
    if (kind != MetricKind.sleep) return
    HLCard(layout = HLCardLayout.rows) {
        HLRowButton({ open(InsightsPageRoute.SleepNight()) }, Modifier.testTag("insights.metric.sleep.hypnogram")) {
            HLRow(
                localizedString("sleep.hypnogram.entry.title"), detail = localizedString("sleep.hypnogram.entry.subtitle"), accessory = HLRowAccessory.Chevron,
                leading = { HLRowGlyph("chart.bar.xaxis") },
            )
        }
    }
}

@Composable
internal fun InsightsMetricScreenState.sleepDerivedBlock() {
    val overview = services.container?.overview ?: return
    if (kind == MetricKind.sleep) SleepInsightsBlock(overview.sleepInsightsStore, overview.sleepInsightsRepo, store.range.rawValue) { sleepDebtDevice = it }
}

// MARK: - The day

@Composable
internal fun InsightsMetricScreenState.intradayPulseBlock() {
    val container = services.container ?: return
    if (IntradayPulseBlock.isAvailable(kind)) IntradayPulseBlock(container.overview.intradayPulseStore, container.settingsStore.resolvedProfileTimeZone, services.settingsStore.unitPreferences)
}

@Composable
internal fun InsightsMetricScreenState.intradayVitalBlock() {
    val container = services.container ?: return
    val vital = IntradayVitalBlock.kind(kind, ServerFeatureKeys.observed.value) ?: return
    IntradayVitalBlock(vital, intradayVitalStore, container.settingsStore.resolvedProfileTimeZone, services.settingsStore.unitPreferences)
}

/** The day of the pulse, or of the blood oxygen or the variability on a server that has it. */
internal suspend fun InsightsMetricScreenState.loadIntradayDay(): Boolean {
    val container = services.container ?: return true
    val zone = container.settingsStore.resolvedProfileTimeZone
    if (IntradayPulseBlock.isAvailable(kind)) return container.overview.intradayPulseStore.load(zone)
    val vital = IntradayVitalBlock.kind(kind, ServerFeatureKeys.observed.value)
    if (vital == null) {
        intradayVitalStore = null
        return true
    }
    val day = intradayVitalStore ?: container.overview.makeIntradayVitalStore(vital).also { intradayVitalStore = it }
    return day.load(zone)
}

@Composable
internal fun InsightsMetricScreenState.sameTimeBaselineBlock() {
    val overview = services.container?.overview ?: return
    SameTimeBaselineBlock.supportedType(kind)?.let { SameTimeBaselineBlock(it, overview.derivedInsightsStore) }
}

// MARK: - Recordings of the watch

/** From the pulse to the recordings of the watch, with the newest result. */
@Composable
internal fun InsightsMetricScreenState.ecgCrossLinkRow(routes: InsightsMetricRoutes) {
    val open = routes.openPage ?: return
    val recordings = services.container?.overview?.ecgStore?.recordings.orEmpty()
    if (kind != MetricKind.pulse || recordings.isEmpty()) return
    HLCard(layout = HLCardLayout.rows) {
        HLRowButton({ open(InsightsPageRoute.Ecg) }, Modifier.testTag("insights.metric.pulse.ecgCrossLink")) {
            HLRow(localizedString("insights.ecg.crossLink.title"), detail = ecgCrossLinkSubtitle(recordings), accessory = HLRowAccessory.Chevron, leading = { HLRowGlyph("waveform.path.ecg") })
        }
    }
}

/** How many there are, and what the newest one said. One without a result adds nothing. */
internal fun ecgCrossLinkSubtitle(recordings: List<EcgRecordingDTO>): String {
    val count = if (recordings.size == 1) localized("insights.ecg.crossLink.recordingsOne") else localized("insights.ecg.crossLink.recordingsMany %lld", recordings.size)
    val latest = recordings.maxByOrNull { it.recordedAt }?.takeIf { it.classification != null } ?: return count
    return count + " " + localized("insights.ecg.crossLink.latestResult %@", EcgPresentation.resultLabel(latest.verdict))
}

// MARK: - Chart

@Composable
internal fun InsightsMetricScreenState.chartBlock(routes: InsightsMetricRoutes) {
    val units = services.settingsStore.unitPreferences
    val part = store.activePartOfDay
    ChartCard(
        kind = kind,
        store = store,
        settingsUnits = units,
        selectedDate = selectedDate,
        onSelect = { selectedDate = it },
        emphasisTint = HLColor.inkGraphite,
        onTapChart = { presentFullscreenChart = true },
        // A chosen part of the day has a caption in place of the change of the whole day.
        rangeDelta = if (part == null) rangeDelta(units) else null,
        headline = coachReadHeadline,
        caption = part?.let { ChartDetailStore.partOfDayCaption(it) },
        summary = if (part == null) MetricPeriodSummary.Model.resolve(store, units) else null,
        context = drawnChartContext,
        openRecord = routes.openRecord,
    )
}

/** The change under the chart. Nothing when there is nothing to compare. */
private fun InsightsMetricScreenState.rangeDelta(settingsUnits: UnitPreferences): MetricRangeDelta? {
    val change = store.rangeChange ?: return null
    val units = store.effectiveUnits(settingsUnits)
    val source = when (change.basis) {
        RangeChange.Basis.firstToLastDay -> MetricRangeDelta.Source.Server(
            delta = store.convertDelta(change.delta, units),
            unit = store.displayUnit(units),
            sentiment = change.sentiment ?: TrendSentiment.neutral,
        )
        RangeChange.Basis.priorWindow -> MetricRangeDelta.Source.PriorWindow(
            delta = store.displayDelta(change, units),
            unit = store.displayUnit(change, units),
            trend = change.trend ?: TrendIndicator.unknown,
        )
        RangeChange.Basis.priorHalf -> MetricRangeDelta.Source.OwnComparison(store.displaySeries?.points?.ifEmpty { null } ?: return null)
    }
    return MetricRangeDelta(source, store.range, MetricValueFormatter.deltaFractionDigits(store.kind, units))
}

// inlined: HLLayout.cardGap 0 of 1: the page sets the gap under the chart
// inlined: SleepHypnogramScreen, InsightsEcgPage: InsightsPageRoute, which the app turns into the page
// inlined: HLSettingsActionRow: HLRow with its chevron
// inlined: HLLayout.cardGap 0 of 1: gap of the grid of cards
