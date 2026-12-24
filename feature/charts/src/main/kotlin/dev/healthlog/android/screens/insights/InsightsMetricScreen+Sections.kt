package dev.healthlog.android.screens.insights

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLStatGrid
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.SeriesStats
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.models.TrendSentiment
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.shortDisplayName
import dev.healthlog.android.screens.charts.ChartCard
import dev.healthlog.android.screens.charts.HeroStrip
import dev.healthlog.android.screens.charts.MetricPeriodSummary
import dev.healthlog.android.screens.charts.StatsRow
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.RangeChange
import dev.healthlog.android.stores.activePartOfDay
import dev.healthlog.android.stores.partOfDayCaption
import dev.healthlog.android.stores.rangeChange

// MARK: - Header

/** The name of the metric and its actions, as on every tab. The line shows the short form, a screen reader the full one. */
@Composable
internal fun InsightsMetricScreenState.metricHeader() {
    HLTabHeader(
        kind.shortDisplayName,
        titleIdentifier = "insights.page.header.title.${kind.rawValue}",
        titleAccessibilityLabel = kind.displayName,
        actions = HLTabHeaderActions(
            HLTabHeaderAction.info(
                InsightsMetricInfo.content(kind, showsCorrelation = correlationPanel != null),
                identifier = "insights.metric.info.${kind.rawValue}",
            ),
        ),
    )
}
// omitted: pageTitle, pageHeading: a device score under the name of its maker, with the page of that score
// omitted: metricHeaderActions, canEditTargetBand, editableTargetMetrics, editorCurrentValues, targetItem: the button of the target editor comes with the editor

// MARK: - 30-day average

@Composable
internal fun InsightsMetricScreenState.statusBlock() {
    val descriptor = statusDescriptor
    if (descriptor != null && descriptor.hasAnyContent) InsightsMetricStatusCard(descriptor)
}

internal val InsightsMetricScreenState.hasStatusCard: Boolean
    get() = statusDescriptor?.hasAnyContent == true

private val InsightsMetricScreenState.statusDescriptor: InsightsMetricStatusCard.Descriptor?
    get() = InsightsMetricStatusDescriptor.build(kind, digest = services.insightsStore.digest)
// omitted: pinToHomeContextMenu: the start page is not there yet
// omitted: statusTargetItem, sleepNights30: read by the cards of other metrics

// MARK: - Blood pressure stats

/** Systolic over diastolic, each under its heading. */
internal fun InsightsMetricScreenState.bloodPressureStatsSection(title: String, stats: SeriesStats?, median: Double?, units: UnitPreferences) =
    HLStatGrid.Section(StatsRow(stats, median, store.displayUnit(units), kind, units).cells, title)

// MARK: - Correlation

/** The comparison this metric owns. The other pairs belong to the pages of the pulse, the weight, the mood and the medications. */
private val InsightsMetricScreenState.correlationPairs: Set<CorrelationPair>
    get() = if (kind == MetricKind.bloodPressure) setOf(CorrelationPair.weightBp) else emptySet()

/** Null without a pair or without enough days for one. The (i) asks too: it explains the card only when it is there. */
internal val InsightsMetricScreenState.correlationPanel: CorrelationsPanel?
    get() {
        val pairs = correlationPairs
        val digest = services.insightsStore.digest
        if (pairs.isEmpty() || digest == null) return null
        return CorrelationsPanel(digest, services.settingsStore.unitPreferences, pairs).takeIf { it.hasAnyCard }
    }

@Composable
internal fun InsightsMetricScreenState.correlationBlock(panel: CorrelationsPanel?) {
    if (panel == null) return
    HLSectionHeader(localizedString("Relationships"), rank = HLSectionRank.area)
    CorrelationsPanel(panel)
}
// omitted: askCoachSheet: the coach, with its package

// MARK: - Last measurement

@Composable
internal fun InsightsMetricScreenState.lastMeasurementBlock() {
    if (store.latestPoint == null) return
    HLSectionHeader(localizedString("Last measurement"), rank = HLSectionRank.area)
    HeroStrip(store, services.settingsStore.unitPreferences)
}
// omitted: sleepHypnogramRow, sleepDerivedBlock, intradayPulseBlock, intradayVitalBlock, sameTimeBaselineBlock, ecgCrossLinkRow, ecgCrossLinkSubtitle: blocks of other metrics, with their pages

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
        context = chartContext,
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
