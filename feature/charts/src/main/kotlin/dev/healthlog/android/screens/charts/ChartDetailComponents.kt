package dev.healthlog.android.screens.charts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChart
import dev.healthlog.android.designsystem.HLChartScrubber
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLScrubCallout
import dev.healthlog.android.designsystem.HLSeriesPointCallout
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStateContainer
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLZoomTransitionRule
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.ReadingBackground
import dev.healthlog.android.designsystem.ReadingBackgroundDisclosure
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.chartTicks
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.hlChartScrub
import dev.healthlog.android.designsystem.hlGlassEffect
import dev.healthlog.android.designsystem.hlZoomSource
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISnappy
import dev.healthlog.android.models.BPDerivedReadout
import dev.healthlog.android.models.ChartContext
import dev.healthlog.android.models.ChartContextLayout
import dev.healthlog.android.models.ChartContextMarks
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.screens.insights.MetricRangeDelta
import dev.healthlog.android.screens.measurements.SleepSplitCaption
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.avg30LastYear
import dev.healthlog.android.stores.chartAgeCaption
import dev.healthlog.android.stores.chartCardAccessibilitySeries
import dev.healthlog.android.stores.chartCardHasError
import dev.healthlog.android.stores.chartCardIsLoading
import dev.healthlog.android.stores.chartCardPoints
import dev.healthlog.android.stores.deltaVsLastYear
import dev.healthlog.android.stores.load
import dev.healthlog.android.stores.loadPartOfDay
import dev.healthlog.android.stores.plotReferenceLines
import dev.healthlog.android.stores.rangeChange
import dev.healthlog.android.stores.rawChartCapLimit
import dev.healthlog.android.util.DeviceLocale
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant

// MARK: - Hero strip

object HeroStrip {
    /** How far the value shrinks before it would wrap: a pressure never breaks inside a number. */
    const val valueMinimumScaleFactor = 0.5f

    // omitted: dateFormat: date(at) writes it

    /** The weekday as inside a sentence: "zondag", never "Zondag". */
    fun date(at: Instant): String = LocaleFormats.current.date(at, "EEEEMMMdjm", DeviceLocale.current, ProfileDay.timeZone)

    /** A value of a whole day has no time to name. */
    fun date(point: SeriesPoint): String =
        if (point.dayKey == null) date(point.at) else LocaleFormats.current.date(point.at, "EEEEMMMd", DeviceLocale.current, HLClock.zone())

    /** From the accessibility sizes on the chip stands below the value. */
    fun stacksDeltaChip(size: DynamicTypeSize): Boolean = size.isAccessibilitySize

    internal fun formattedValue(point: SeriesPoint, kind: MetricKind, units: UnitPreferences): String {
        MetricDurationFormat.text(point.value, kind = kind)?.let { return it }
        val secondary = point.secondary
        if (secondary != null) return MetricValueFormatter.formatBloodPressure(systolic = point.value, diastolic = secondary, units = units)
        return MetricValueFormatter.formatScalar(point.value, kind, units, MetricValueFormatter.GlucoseSourceState.seriesPreConvertedGlucose)
    }
    // omitted: matchedNamespace: the start page is not there yet, its tile cannot grow into this value
}

/** The latest reading: the page's one large figure, its change, when it was taken and what follows from it. */
@Composable
fun HeroStrip(store: ChartDetailStore, settingsUnits: UnitPreferences, modifier: Modifier = Modifier) {
    val latest = store.latestPoint ?: return
    // Glucose stays in the unit the series arrived in.
    val units = store.effectiveUnits(settingsUnits)
    val background = store.headlineReading?.let { ReadingBackground.of(it, namesSource = true, explainsLock = false) }
    ReadingBackgroundDisclosure(background, modifier) { row, note -> HeroCard(store, latest, units, row, note) }
}

/** The card is one button, and the change on it has a name of its own. A button with a name no longer reads its plain words, so each of them is named as well. */
private fun Modifier.spokenInCard(text: String): Modifier = semantics { contentDescription = text }

@Composable
private fun HeroCard(store: ChartDetailStore, latest: SeriesPoint, units: UnitPreferences, modifier: Modifier, note: (@Composable () -> Unit)?) {
    HLCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            val unit = MetricDurationFormat.unit(store.displayUnit(units), kind = store.kind)
            val value = @Composable { valueModifier: Modifier ->
                Row(valueModifier, horizontalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                    val number = HeroStrip.formattedValue(latest, store.kind, units)
                    Text(
                        number, HLTextRole.heroValue,
                        Modifier.weight(1f, fill = false).alignByBaseline().spokenInCard(number), lineLimit = 1, minimumScaleFactor = HeroStrip.valueMinimumScaleFactor,
                    )
                    if (unit.isNotEmpty()) Text(unit, HLTextRole.valueUnit, Modifier.alignByBaseline().spokenInCard(unit), lineLimit = 1)
                }
            }
            val chip: (@Composable () -> Unit)? = store.rangeChange?.let { change ->
                {
                    HeroDeltaChip(
                        delta = store.displayDelta(change, units),
                        unit = store.displayUnit(change, units),
                        sentiment = change.sentiment,
                        basis = change.basis,
                        kind = store.kind,
                        symbol = change.symbol,
                        fractionDigits = MetricValueFormatter.deltaFractionDigits(store.kind, units),
                    )
                }
            }
            // The chip stands at the top of the row, on the height of the one of the card below.
            if (HeroStrip.stacksDeltaChip(LocalDynamicTypeSize.current)) {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                    value(Modifier)
                    chip?.invoke()
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HLSpace.xs * 3)) {
                    value(Modifier.weight(1f))
                    chip?.invoke()
                }
            }
            val date = HeroStrip.date(latest)
            Text(date, HLTextRole.rowSubtitle, Modifier.spokenInCard(date))
            SleepSplitCaption(store.latestRawMeasurement?.sleepSplit)
            if (store.kind == MetricKind.bloodPressure) {
                BPDerivedReadout.derive(systolic = latest.value, diastolic = latest.secondary)?.let {
                    val derived = localizedString("insights.bp.derived.units %lld %lld", it.pulsePressure, it.meanArterialPressure)
                    Text(derived, HLTextRole.rowSubtitle, Modifier.testTag("insights.metric.bp.derived").spokenInCard(derived))
                }
            }
            // Not there in the first year.
            store.avg30LastYear?.let { lastYear ->
                YearOverYearRow(
                    baseline = store.convertSummaryValue(lastYear, units),
                    delta = store.deltaVsLastYear?.let { store.convertSummaryDelta(it, units) },
                    unit = store.summaryDisplayUnit(units),
                    fractionDigits = MetricValueFormatter.deltaFractionDigits(store.kind, units),
                )
            }
            note?.invoke()
        }
    }
}

// MARK: - The line under the chart

/** What the chart is narrowed to, else the comparison with the period before, else an empty line of the same height. */
sealed interface ChartCardFootLine {
    data class Caption(val text: String) : ChartCardFootLine
    data class Delta(val delta: MetricRangeDelta) : ChartCardFootLine
    data object Reserved : ChartCardFootLine

    val isReserved: Boolean get() = this == Reserved

    companion object {
        fun resolve(caption: String?, delta: MetricRangeDelta?): ChartCardFootLine = when {
            caption != null -> Caption(caption)
            delta != null && MetricRangeDelta.resolve(delta.source) != null -> Delta(delta)
            else -> Reserved
        }
    }
}

// MARK: - Chart card

object ChartCard {
    /** The stored point behind a converted one: the callout converts the value itself. */
    fun canonicalPoint(`for`: SeriesPoint, points: List<SeriesPoint>): SeriesPoint = points.firstOrNull { it.id == `for`.id } ?: `for`

    /** Never: the extreme of a window is no record. Those are on the page of the records. */
    @Suppress("UNUSED_PARAMETER")
    fun marksPersonalRecord(point: SeriesPoint, points: List<SeriesPoint>, kind: MetricKind): Boolean = false

    /** What is spoken when the finger reaches a new reading: what the callout shows. */
    fun scrubAnnouncement(at: Instant, points: List<SeriesPoint>, kind: MetricKind, units: UnitPreferences, unit: String): String? {
        val point = HLChartScrubber.nearest(at, points) { it.at } ?: return null
        return HLScrubCallout.spokenText(
            title = HLSeriesPointCallout.title(point),
            value = HLSeriesPointCallout.value(point, kind, units),
            unit = unit,
            marksRecord = marksPersonalRecord(point, points, kind),
        )
    }

    /** The chosen period up to now. The axis follows the choice, not the readings. */
    internal fun xDomain(store: ChartDetailStore, points: List<SeriesPoint>): ClosedRange<Instant> =
        MetricChartScale.xDomain(store.range, dates = points.map { it.at }, now = HLClock.now()) ?: MetricChartScale.dataDomain(points.map { it.at })

    /** Null without a context, or when nothing of it falls into the window. */
    internal fun contextMarks(context: ChartContext?, store: ChartDetailStore, units: UnitPreferences): ChartContextMarks? {
        if (context == null) return null
        val plotted = store.plotPoints(store.chartCardPoints, units)
        if (plotted.size < 2) return null
        // In the zone of the axis: the values of whole days stand on the days of this device, see `onDeviceDays`.
        return ChartContextLayout.resolve(
            context, window = xDomain(store, plotted), rangeDays = store.range.rawValue, showCycle = ChartContextChoice.showCyclePhases, timeZone = HLClock.zone(),
        )
    }
}

/**
 * The chart in its card: the period, the usual range, the chart, what happened
 * around it and what the period changed. A tap on the card opens the chart
 * alone on the screen.
 */
@Composable
fun ChartCard(
    kind: MetricKind,
    store: ChartDetailStore,
    settingsUnits: UnitPreferences,
    selectedDate: Instant?,
    onSelect: (Instant?) -> Unit,
    emphasisTint: Color,
    onTapChart: () -> Unit,
    modifier: Modifier = Modifier,
    rangeDelta: MetricRangeDelta? = null,
    /** The usual range. */
    headline: String? = null,
    /** What the chart is narrowed to, in place of the change. */
    caption: String? = null,
    summary: MetricPeriodSummary.Model? = null,
    context: ChartContext? = null,
    /** How to open the page behind a mark of the context, null where the app has none. */
    openRecord: (RelatedLink) -> (() -> Unit)? = { null },
) {
    val units = store.effectiveUnits(settingsUnits)
    val phase = ChartCardPhase.resolve(store.chartCardPoints.size, store.dataState, store.chartCardIsLoading, store.chartCardHasError)
    HLStateContainer(if (phase == ChartCardPhase.loading) HLLoadPhase.Loading else HLLoadPhase.Loaded, skeleton = { ChartCardSkeleton(modifier) }, empty = {}) {
        when (phase) {
            ChartCardPhase.loading -> Unit
            ChartCardPhase.chart -> {
                val open by rememberUpdatedState(onTapChart)
                var plotSpan by remember { mutableStateOf<ChartPlotSpan?>(null) }
                HLCard(localizedString("Trend"), modifier.testTag("chart.card").hlZoomSource(HLZoomTransitionRule.chart).pointerInput(Unit) { detectTapGestures { open() } }) {
                    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                        if (summary != null) MetricPeriodSummary(summary)
                        if (headline != null) {
                            Text(
                                headline, HLTextRole.prose, Modifier.fillMaxWidth().testTag("chart.card.headline"),
                                lineLimit = if (LocalDynamicTypeSize.current.isAccessibilitySize) null else 2,
                            )
                        }
                        if (kind == MetricKind.bloodPressure) BloodPressureChartLegend()
                        // Dimmed while another period loads, so it reads as "updating" and never as frozen.
                        val dimmed by animateFloatAsState(if (store.chartCardIsLoading) 0.45f else 1f, hlAnimation(tween(200, easing = EaseInOut)), label = "reload")
                        BoxWithConstraints(contentAlignment = Alignment.Center) {
                            MetricChart(
                                kind, store, units, selectedDate, onSelect, context, emphasisTint,
                                height = chartHeight(maxWidth),
                                modifier = Modifier.alpha(dimmed),
                                open = open,
                                onPlotSpan = { plotSpan = it },
                            )
                            // By its full name: the one of the column around it would be taken otherwise.
                            androidx.compose.animation.AnimatedVisibility(
                                store.chartCardIsLoading, enter = fadeIn(hlAnimation(tween(200))), exit = fadeOut(hlAnimation(tween(200))),
                            ) { ReloadAffordance() }
                        }
                        ChartCard.contextMarks(context, store, units)?.let {
                            ChartContextParts(it, plotSpan, ChartContextChoice.showCyclePhases, ChartContextChoice::set, openRecord)
                        }
                        when (val line = ChartCardFootLine.resolve(caption, rangeDelta)) {
                            is ChartCardFootLine.Caption -> CardLine(line.text, "chart.card.caption")
                            is ChartCardFootLine.Delta -> MetricRangeDelta(line.delta)
                            // Every chart card has one height.
                            ChartCardFootLine.Reserved -> Text(" ", HLTextRole.note, Modifier.clearAndSetSemantics {})
                        }
                        store.rawChartCapLimit?.let { CardLine(localizedString("chart.card.rawCapped %lld", it), "chart.card.rawCapped") }
                    }
                }
            }
            ChartCardPhase.singlePoint -> InsufficientDataCard(kind, hasOnePoint = true, modifier = modifier)
            ChartCardPhase.empty -> InsufficientDataCard(kind, hasOnePoint = false, modifier = modifier)
            // A failed load says so instead of passing for an empty history.
            ChartCardPhase.failed -> HLCard(modifier = modifier.testTag("chart.card.failed")) {
                HLErrorState(
                    retry = {
                        store.load()
                        store.loadPartOfDay()
                    },
                )
            }
        }
    }
}

/** As tall as the chart will be on this screen, so that nothing below it moves. */
@Composable
private fun chartHeight(width: Dp): Dp =
    MetricChartHeight.height(visibleHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }, width = width)

/** The card of the chart while its first load runs: iOS shows a spinner here. */
@Composable
private fun ChartCardSkeleton(modifier: Modifier) = HLCard(localizedString("Trend"), modifier) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        BoxWithConstraints { HLSkeleton(height = chartHeight(maxWidth)) }
        Text(" ", HLTextRole.note, Modifier.clearAndSetSemantics {})
    }
}

/** The line under the chart, in the one meta size of a card. */
@Composable
private fun CardLine(text: String, identifier: String) = Text(text, HLTextRole.note, Modifier.fillMaxWidth().testTag(identifier))

/** "It is working", over the dimmed chart. */
@Composable
private fun ReloadAffordance() =
    Box(Modifier.clearAndSetSemantics { testTag = "chart.card.loading" }.hlGlassEffect(fallback = HLSurface.secondary).padding(HLSpace.md)) { ProgressView() }

/**
 * The chart itself, the same in the card and on the whole screen: what
 * happened around the metric, the target, the server's lines, the readings,
 * and over them the words of the lines and the reading under the finger.
 */
@Composable
internal fun MetricChart(
    kind: MetricKind,
    store: ChartDetailStore,
    units: UnitPreferences,
    selectedDate: Instant?,
    onSelect: (Instant?) -> Unit,
    context: ChartContext?,
    emphasisTint: Color,
    height: Dp,
    modifier: Modifier = Modifier,
    open: (() -> Unit)? = null,
    onPlotSpan: (ChartPlotSpan) -> Unit = {},
) {
    val points = store.chartCardPoints
    if (points.size < 2) return
    val plotted = store.plotPoints(points, units)
    val unit = store.displayUnit(units)
    val references = store.referenceLineMarks(units)
    val bands = MetricTargetBand.bands(from = store.plotReferenceLines(units))
    val marks = ChartCard.contextMarks(context, store, units)
    val dates = ChartCard.xDomain(store, plotted)
    // The scale of iOS can be logarithmic; no page of iOS 1.7.0 switches it on.
    val domain = MetricChartScale.valueDomain(plotted, store.plotReferenceLines(units), kind, unit, useLog = false)
    val typeSize = LocalDynamicTypeSize.current
    val ticks = chartTicks(domain, MetricChartScale.axisValues(domain, kind, useLog = false, isAccessibilitySize = typeSize.isAccessibilitySize), typeSize)
    val selected = selectedDate?.let { date -> HLChartScrubber.nearest(date, plotted) { it.at } }
    val shown = rememberGlide(store, dates, domain)
    val descriptor = ChartsAccessibility.makeDescriptor(store.chartCardAccessibilitySeries(units), kind, unit, MetricValueFormatter.deltaFractionDigits(kind, units))
    val loading = localizedString("Loading")
    // What is read out of an old state says how old it is, before its numbers.
    val spoken = listOfNotNull(store.chartAgeCaption(), descriptor.summary).joinToString(", ")
    val hint = localizedString("Double-tap to open the chart full screen")
    HLChart(
        dates = dates,
        domain = domain,
        ticks = ticks,
        unit = MetricDurationFormat.axisUnit(unit, kind = kind),
        modifier = modifier.semantics {
            contentDescription = descriptor.title
            stateDescription = if (store.chartCardIsLoading) loading else spoken
            if (open != null) {
                role = Role.Button
                onClick(hint) { open(); true }
            }
        },
        height = height,
        label = if (MetricDurationFormat.isDuration(kind)) MetricDurationFormat::axisLabel else null,
        shownDates = shown.dates,
        shownDomain = shown.domain,
        onPlotSpan = { leading, width -> onPlotSpan(ChartPlotSpan(leading, width)) },
        behind = { proxy ->
            with(ChartContextChartContent) { draw(proxy, marks, domain) }
            drawBands(proxy, bands)
        },
        underlay = { proxy -> with(references) { Labels(proxy) } },
        overlay = { proxy ->
            Box(Modifier.fillMaxSize().hlChartScrub(selectedDate, proxy, onSelect) { ChartCard.scrubAnnouncement(it, points, kind, units, unit) }) {
                if (selected != null) {
                    with(HLChartScrubber) {
                        HLSeriesPointCallout(
                            ChartCard.canonicalPoint(selected, points), kind, units,
                            Modifier.align(Alignment.TopStart).overSelection(proxy, selected.at),
                            displayUnit = unit,
                        )
                    }
                }
            }
        },
    ) { proxy ->
        drawMarks(proxy, kind, plotted, emphasisTint, references)
        if (selected != null) with(HLChartScrubber) { drawSelection(proxy, selected.at, selected.value, selected.secondary) }
    }
}

private class Scales(val dates: ClosedRange<Instant>, val domain: ClosedFloatingPointRange<Double>)

/** `.hlAnimation(.snappy(duration: 0.35), value: store.range)`: another period glides, a new answer does not. */
@Composable
private fun rememberGlide(store: ChartDetailStore, dates: ClosedRange<Instant>, domain: ClosedFloatingPointRange<Double>): Scales {
    val target = Scales(dates, domain)
    val progress = remember { Animatable(1f) }
    var from by remember { mutableStateOf(target) }
    val last = remember { arrayOf(store.range to target) }
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val range = store.range
    val changed = last[0].first != range
    if (changed && !reduceMotion) from = last[0].second
    LaunchedEffect(range) {
        if (last[0].first == range || reduceMotion) return@LaunchedEffect
        last[0] = range to target
        progress.snapTo(0f)
        progress.animateTo(1f, swiftUISnappy(0.35))
    }
    if (!changed || reduceMotion) last[0] = range to target
    // The frame of the change still shows the old scales, the glide begins with the next one.
    val share = if (changed && !reduceMotion) 0.0 else progress.value.toDouble()
    if (share >= 1.0) return target
    fun between(a: Double, b: Double) = a + (b - a) * share
    val start = between(0.0, dates.start.timeIntervalSince(from.dates.start))
    val end = between(0.0, dates.endInclusive.timeIntervalSince(from.dates.endInclusive))
    return Scales(
        from.dates.start.addingTimeInterval(start)..from.dates.endInclusive.addingTimeInterval(end),
        between(from.domain.start, domain.start)..between(from.domain.endInclusive, domain.endInclusive),
    )
}

/** Which line is which: the shape of each series in the tone it is drawn in. The two are told apart without colour. */
@Composable
fun BloodPressureChartLegend(modifier: Modifier = Modifier) {
    Row(modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        entry("circle.fill", HLChartTints.series, "insights.bp.stats.systolic")
        entry("diamond.fill", HLChartTints.seriesLow, "insights.bp.stats.diastolic")
    }
}

@Composable
private fun entry(symbol: String, tint: Color, title: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
        // `.imageScale(.small)`: four fifths of the symbol.
        Image(symbol, font = Font.hlIcon(HLIconSize.xs * 0.8f), foregroundStyle = tint)
        Text(localizedString(title), HLTextRole.chartMark)
    }
}

// omitted: ChartDescriptor, makeChartDescriptor, updateChartDescriptor: a wrapper UIKit asks for; the chart speaks the descriptor itself
// inlined: zoomNamespace, zoomSourceID: HLZoomTransitionRule.chart
// inlined: hlMeasurePlotSpan: HLChart hands its proxy to what lies over it
// inlined: HLReadingHero: HeroCard
