package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import dev.healthlog.android.designsystem.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLAdaptiveStack
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLChart
import dev.healthlog.android.designsystem.HLChartAX
import dev.healthlog.android.designsystem.HLChartRole
import dev.healthlog.android.designsystem.HLChartScrubber
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRangeOption
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLScoreRingLockup
import dev.healthlog.android.designsystem.HLScrubCallout
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSettingsIconChip
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStepperHeader
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeRange
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.HlPeriodBar
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.accessibilityChartDescriptor
import dev.healthlog.android.designsystem.hlChartScrub
import dev.healthlog.android.designsystem.hlScoreBand
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.month
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.ScoreDayPoint
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.repositories.series
import dev.healthlog.android.screens.dashboard.target
import dev.healthlog.android.screens.timeline.symbol
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import java.time.Instant

/** The page "History": a day to pick, its ring with the days as bars, what counted that day, all values, and how the number is made. */
@Composable
fun ScoreTimelinePage(
    model: ScoreTimelineModel,
    sourcesTopic: MedicalSourceTopic,
    window: ScoreTimelineModel.Window,
    onWindow: (ScoreTimelineModel.Window) -> Unit,
    onPick: (String) -> Unit,
    /** A tap on a part that leads somewhere. Null draws every part plain. */
    onSelect: ((ScoreDetailModel.Target) -> Unit)? = null,
    withheldRow: @Composable () -> Unit = {},
    /** What only one score has beside its parts. */
    notes: @Composable () -> Unit = {},
    /** What only one score has in "Calculation". */
    methodExtras: @Composable () -> Unit = {},
    /** The stored days of a longer time than the page has. */
    history: suspend (days: Int) -> List<ScoreDayPoint> = { emptyList() },
) = HlPeriodBar(ScoreTimelineModel.Window.entries, window, onWindow, label = localizedString("Time range")) {
    HLPage(Modifier.testTag("insights.scoreTimeline.${model.id}")) {
        HLStepperHeader(
            model.dayLabel(), Modifier.fillMaxWidth(),
            previousLabel = localizedString("insights.intraday.previousDay"), nextLabel = localizedString("insights.intraday.nextDay"),
            canGoPrevious = model.canGoPrevious, canGoNext = model.canGoNext, identifier = "insights.scoreTimeline.day",
            previous = { model.previousDay?.let(onPick) }, next = { model.nextDay?.let(onPick) },
        )
        CourseCard(model, window, onPick)
        Parts(model, onSelect)
        // A part held back that day after a self-check: the way to help stands where the part would.
        if (model.withheld) withheldRow()
        notes()
        Closing(model, sourcesTopic, onPick, methodExtras, history)
    }
}

@Composable
private fun CourseCard(model: ScoreTimelineModel, window: ScoreTimelineModel.Window, onPick: (String) -> Unit) = HLCard(modifier = Modifier.testTag("insights.scoreTimeline.card")) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
        HLAdaptiveStack(spacing = HLSpace.md) { row ->
            val centred = if (row == null) Modifier else with(row) { Modifier.align(Alignment.CenterVertically) }
            HLScoreRingLockup(model.fraction, model.scoreText, model.tone, model.ringStatement(), centred, isLoad = model.isLoad, diameter = HLScoreRingLockup.pageDiameter)
            if (model.coverage != null || model.mean != null) {
                Column(centred.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.xxs)) {
                    model.coverage?.let { Text(it, HLTextRole.rowTitle) }
                    model.mean?.let { Text(it, HLTextRole.rowSubtitle) }
                }
            }
        }
        ScoreTimelineBars(model.visibleBars(window), model.selectedDay, model.title, onPick)
    }
}

@Composable
private fun Parts(model: ScoreTimelineModel, onSelect: ((ScoreDetailModel.Target) -> Unit)?) {
    if (model.factors.isEmpty() && model.factorsNote == null) return
    Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
        HLSectionHeader(ScoreDetailModel.contributorsTitle, rank = HLSectionRank.area)
        if (model.factors.isEmpty()) {
            HLCard(modifier = Modifier.testTag("insights.scoreTimeline.noFactors")) { Text(model.factorsNote.orEmpty(), HLTextRole.factLabel, Modifier.fillMaxWidth()) }
        } else {
            HLCard(layout = HLCardLayout.rows) { for (factor in model.factors) ScoreTimelineFactorRow(factor, onSelect) }
        }
    }
}

@Composable
private fun Closing(
    model: ScoreTimelineModel,
    sourcesTopic: MedicalSourceTopic,
    onPick: (String) -> Unit,
    methodExtras: @Composable () -> Unit,
    history: suspend (Int) -> List<ScoreDayPoint>,
) {
    val stack = LocalHlSheetStack.current
    val allValues = localizedString("All values")
    val method = localizedString("insights.scoreDetail.method")
    HLCard(layout = HLCardLayout.rows) {
        HLRowButton({ stack?.push(allValues) { ScoreTimelineValuesPage(model, { onPick(it); stack.pop() }, history) } }, Modifier.testTag("insights.scoreTimeline.allValues")) {
            HLRow(allValues, value = "${model.bars.size}", accessory = HLRowAccessory.Chevron) {
                HLSettingsIconChip(ScoreFactorSymbol.allValues, HLText.secondary)
            }
        }
        HLRowButton({ stack?.push(method) { ScoreTimelineMethodPage(model.method, sourcesTopic, methodExtras) } }, Modifier.testTag("insights.scoreTimeline.method")) {
            HLRow(method, accessory = HLRowAccessory.Chevron) { HLSettingsIconChip(ScoreFactorSymbol.method, HLText.secondary) }
        }
    }
}

@Composable
private fun ScoreTimelineFactorRow(factor: ScoreTimelineModel.Factor, onSelect: ((ScoreDetailModel.Target) -> Unit)?) {
    val target = factor.target.takeIf { onSelect != null }
    val identifier = "insights.scoreTimeline.factor.${factor.id}"
    val content = @Composable { modifier: Modifier ->
        HLRow(factor.label, modifier, detail = factor.meta, value = factor.valueText, valueTint = hlScoreBand(factor.band, HLText.primary)) {
            factor.symbol?.let { HLSettingsIconChip(it, HLText.secondary) }
        }
    }
    if (target != null && onSelect != null) {
        HLRowButton({ onSelect(target) }, Modifier.clearAndSetSemantics {
            contentDescription = factor.spokenLabel
            role = Role.Button
            onClick(localized("Double-tap to open detail view")) { onSelect(target); true }
            testTag = identifier
        }) { content(Modifier) }
    } else {
        content(Modifier.clearAndSetSemantics { contentDescription = factor.spokenLabel; testTag = identifier })
    }
}

object ScoreTimelineBars {
    /** The floors of the bands and the top. */
    val ticks = listOf(50.0, 70.0, 100.0)
    val domain = 0.0..100.0

    /** The stored day nearest to a tap between two bars. */
    fun day(nearest: Instant, `in`: List<ScoreTimelineModel.Bar>): String? = HLChartScrubber.nearest(nearest, `in`) { it.date }?.day

    internal fun valueText(value: Double): String = HLValueFormat.number(value, fractionDigits = 0..0)

    internal fun descriptor(bars: List<ScoreTimelineModel.Bar>, title: String) = HLChartAX.singleSeries(
        title = title,
        summary = localized("insights.scoreDetail.bars.summary %lld", bars.size),
        xAxisTitle = localized("Date"),
        yAxisTitle = title,
        seriesName = title,
        points = bars.mapIndexed { index, bar -> HLChartAX.Point(index.toDouble(), bar.value, HLDateFormat.dayMonth(bar.date)) },
    )
}

/** The days as bars, the picked one in the ink of a series. A tap picks a day, a finger moved across reads the values. */
@Composable
fun ScoreTimelineBars(bars: List<ScoreTimelineModel.Bar>, selectedDay: String, title: String, onPick: (String) -> Unit) {
    if (bars.isEmpty()) return
    var selectedDate by remember { mutableStateOf<Instant?>(null) }
    val selected = selectedDate?.let { date -> HLChartScrubber.nearest(date, bars) { it.date } }
    val haptics = LocalHapticFeedback.current
    OnChange(selectedDay) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    val halfDay = 43_200.0
    val dates = bars.first().date.addingTimeInterval(-halfDay)..bars.last().date.addingTimeInterval(halfDay)
    HLChart(
        dates = dates, domain = ScoreTimelineBars.domain, ticks = ScoreTimelineBars.ticks, unit = "", height = HLChartStyle.height(HLChartRole.side),
        modifier = Modifier.testTag("insights.scoreTimeline.bars").accessibilityChartDescriptor(ScoreTimelineBars.descriptor(bars, title)),
        overlay = { proxy ->
            Box(
                Modifier.fillMaxSize().hlChartScrub(
                    selectedDate, proxy, { selectedDate = it },
                    announcement = { date ->
                        HLChartScrubber.nearest(date, bars) { it.date }?.let {
                            HLScrubCallout.spokenText(HLDateFormat.dayMonth(it.date), ScoreTimelineBars.valueText(it.value), unit = null, marksRecord = false)
                        }
                    },
                    onPick = { date -> ScoreTimelineBars.day(nearest = date, bars)?.takeIf { it != selectedDay }?.let(onPick) },
                ),
            ) {
                if (selected != null) {
                    with(HLChartScrubber) {
                        HLScrubCallout(HLDateFormat.dayMonth(selected.date), ScoreTimelineBars.valueText(selected.value), Modifier.align(Alignment.TopStart).overSelection(proxy, selected.date))
                    }
                }
            }
        },
    ) { proxy ->
        // A bar takes the day less the gap Swift Charts leaves between two.
        val day = proxy.x(dates.start.addingTimeInterval(2 * halfDay)) - proxy.x(dates.start)
        val width = day * 0.8f
        for (bar in bars) {
            val top = proxy.y(bar.value)
            drawRoundRect(
                if (bar.day == selectedDay) HLChartTints.series else HLChartTints.seriesLow,
                Offset(proxy.x(bar.date) - width / 2, top), Size(width, size.height - top), CornerRadius(2.dp.toPx()),
            )
        }
        if (selected != null) with(HLChartScrubber) { drawSelection(proxy, selected.date, selected.value) }
    }
}

/** Every day with a score, newest first, over a month, three months or the whole record. */
@Composable
fun ScoreTimelineValuesPage(model: ScoreTimelineModel, onPick: (String) -> Unit, history: suspend (days: Int) -> List<ScoreDayPoint>) {
    var range by rememberSaveable { mutableStateOf(ScoreTimelineValuesRange.month) }
    val loaded = remember { mutableStateMapOf<ScoreTimelineValuesRange, List<ScoreTimelineModel.Bar>>() }
    // The month is the window of the page itself; a longer time is read once.
    LaunchedEffect(range) { if (range != ScoreTimelineValuesRange.month && range !in loaded) loaded[range] = ScoreTimelineModel.bars(history(range.days)) }
    val shown = (if (range == ScoreTimelineValuesRange.month) model.bars else loaded[range].orEmpty()).asReversed()
    HlPeriodBar(ScoreTimelineValuesRange.entries, range, { range = it }, label = localizedString("Time range")) {
        HLPage(Modifier.testTag("insights.scoreTimeline.values")) {
            if (shown.isNotEmpty()) {
                HLCard(layout = HLCardLayout.rows) {
                    for (bar in shown) {
                        val row = @Composable { HLRow(HLDateFormat.dayMonth(bar.date), value = ScoreTimelineBars.valueText(bar.value)) }
                        if (model.isInWindow(bar.day)) HLRowButton({ onPick(bar.day) }, Modifier.testTag("insights.scoreTimeline.values.${bar.day}")) { row() } else row()
                    }
                }
            }
        }
    }
}

/** `ScoreTimelineValuesPage.Range` */
enum class ScoreTimelineValuesRange(val days: Int) : HLRangeOption {
    month(30), quarter(90), all(3650);

    override val label: String
        get() = when (this) {
            month -> HLTimeRange.month.label
            quarter -> "3M"
            all -> HLTimeRange.all.label
        }
    override val rangeAccessibilityLabel: String
        get() = when (this) {
            month -> HLTimeRange.month.rangeAccessibilityLabel
            quarter -> localized("timeline.period.quarter")
            all -> HLTimeRange.all.rangeAccessibilityLabel
        }
}

/** Where the number comes from, what goes in with which share, which range is good, and the standard behind it. */
@Composable
fun ScoreTimelineMethodPage(method: ScoreTimelineModel.Method, sourcesTopic: MedicalSourceTopic, extras: @Composable () -> Unit = {}) = HLPage(Modifier.testTag("insights.scoreTimeline.methodPage")) {
    MethodGroup("insights.scoreDetail.method.origin", method.origin)
    MethodGroup("insights.scoreDetail.method.inputs", method.inputs)
    MethodGroup("insights.scoreDetail.method.criteria", method.criteria)
    extras()
    val openURL = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
        HLSectionHeader(localizedString("Source"), rank = HLSectionRank.area)
        for (row in method.standard) {
            // An address the phone cannot open is no link.
            val link = row.link?.takeIf { it.startsWith("https://") } ?: continue
            HLCard(modifier = Modifier.testTag("insights.scoreTimeline.method.standard"), layout = HLCardLayout.rows) {
                HLRowButton({ openURL.openUri(link) }) { HLRow(row.title, accessory = HLRowAccessory.External) }
            }
        }
        HLCard { HLSourcesLink(sourcesTopic, Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun MethodGroup(title: String, rows: List<ScoreTimelineModel.MethodRow>) {
    if (rows.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
        HLSectionHeader(localizedString(title), rank = HLSectionRank.area)
        HLCard(layout = HLCardLayout.rows) { for (row in rows) HLRow(row.title, detail = row.detail, value = row.value) }
    }
}

// inlined: dayPicker, partsColumn, ScoreTimelineSymbol: in the page
// omitted: HLPageColumnsContent: two columns stand from 700 points on, the width of an iPad
// inlined: ringDiameter, floor: sizes in the composables above
// inlined: InsightsHealthScoreWithheldRow: InsightsHealthScoreSheet.kt
// inlined: ScoreTimelineSymbol: the mark of the bar above
// inlined: hlSheetStack: HLSheetScaffold
// omitted: hlContainerGap: spacing of a wide window
// inlined: HLLayout.cardGap 3 of 8: one composable for the groups
// omitted: t_value_8e37: name of a mark in Swift Charts, which nobody reads
