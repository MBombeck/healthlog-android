package dev.healthlog.android.screens.nutrition

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLChart
import dev.healthlog.android.designsystem.HLChartAX
import dev.healthlog.android.designsystem.HLChartReferenceLines
import dev.healthlog.android.designsystem.HLChartRole
import dev.healthlog.android.designsystem.HLChartScrubber
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLHistoryRow
import dev.healthlog.android.designsystem.HLInfoContent
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLReadingHero
import dev.healthlog.android.designsystem.HLReadingHeroStyle
import dev.healthlog.android.designsystem.HLScrubCallout
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStatCell
import dev.healthlog.android.designsystem.HLStatGrid
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.HLZoomTransitionRule
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.accessibilityChartDescriptor
import dev.healthlog.android.designsystem.automaticDomain
import dev.healthlog.android.designsystem.chartTicks
import dev.healthlog.android.designsystem.height
import dev.healthlog.android.designsystem.hlChartScrub
import dev.healthlog.android.designsystem.hlZoomSource
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.NutrientCode
import dev.healthlog.android.models.NutrientDailySeriesDTO
import dev.healthlog.android.models.NutrientDisplay
import dev.healthlog.android.models.NutrientPersonalTarget
import dev.healthlog.android.models.NutrientReferenceDTO
import dev.healthlog.android.models.NutrientReferenceDirection
import dev.healthlog.android.models.NutrientReferenceKind
import dev.healthlog.android.models.NutrientTargetDirection
import dev.healthlog.android.screens.charts.FullscreenChartFrame
import dev.healthlog.android.stores.NutrientLatestBreakdown
import dev.healthlog.android.stores.NutrientStore
import dev.healthlog.android.stores.latestBreakdown
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.min

/**
 * One nutrient: the newest day with a value, the reference and the own target
 * it is held against, the figures and the bars of the window, and every day
 * with a value. The window is the server's, so its section names it and no
 * period is offered.
 */
@Composable
fun NutrientDetailScreen(code: NutrientCode, store: NutrientStore, onBack: () -> Unit) {
    var showsTargetEditor by remember { mutableStateOf(false) }
    var showsFullscreen by remember { mutableStateOf(false) }
    val load = suspend {
        store.loadDaily(code)
        store.loadTargets()
    }
    LaunchedEffect(code) { load() }
    val name = NutrientDisplay.name(code)
    val series = store.dailyByCode[code]
    HLNavigationPage(onBack, pushedHead = name) {
        HlPullToRefresh(load) {
            HLPage {
                // The head stands in every state, so the title does not jump when the days arrive.
                HLTabHeader(name, titleIdentifier = "insights.page.header.title.nutrient", actions = pageActions(code, store, { showsTargetEditor = true }) { showsFullscreen = true })
                when {
                    series != null -> {
                        LastDaySection(series, store.latestBreakdown(code))
                        ReferenceSection(code, series)
                        store.personalTarget(code)?.let { PersonalTargetSection(series, it) }
                        WindowSection(name, series, store.personalTarget(code), showsFullscreen) { showsFullscreen = it }
                        HistorySection(series)
                    }
                    code in store.loadingDaily -> HLCard { Box(Modifier.fillMaxWidth().heightIn(min = HLChartStyle.height(HLChartRole.side)), Alignment.Center) { ProgressView() } }
                    else -> HLEmptyState("leaf", localizedString("nutrients.detail.empty.title"))
                }
                HLSyncStatusFooter(screenLoading = code in store.loadingDaily)
            }
        }
    }
    Sheet(showsTargetEditor && series != null, onDismiss = { showsTargetEditor = false }) { NutrientTargetEditorSheet(code, wireUnit = series?.unit.orEmpty(), store = store) }
}

object NutrientDetailScreen {
    fun info(`for`: NutrientCode): HLInfoContent = HLInfoContent(
        title = NutrientDisplay.name(`for`),
        identifier = "nutrients.detail.info.sheet",
        topic = MedicalSourceTopic.Nutrition,
        sections = listOfNotNull(HLInfoContent.Section.method(MedicalSourceTopic.Nutrition)),
    )

    /** The day the figure is the sum of, so without a time. */
    fun dateText(day: String, now: Instant = HLClock.now(), defaults: UserDefaults = UserDefaults.standard): String =
        CalendarDate.localDay(day)?.let { HLReadingHeroStyle.dateText(it, hasTime = false, now = now, defaults = defaults) } ?: day

    /** "Reference value (PRI)". A kind this app cannot name leaves the direction alone. */
    fun referenceHeadline(reference: NutrientReferenceDTO): String {
        val direction = localized(if (reference.direction == NutrientReferenceDirection.upperGuidance) "nutrients.reference.direction.upper" else "nutrients.reference.direction.target")
        val kind = when (reference.kind) {
            NutrientReferenceKind.pri -> localized("nutrients.reference.kind.pri")
            NutrientReferenceKind.ai -> localized("nutrients.reference.kind.ai")
            NutrientReferenceKind.safeLevel -> localized("nutrients.reference.kind.safeLevel")
            NutrientReferenceKind.unknown -> return direction
        }
        return "$direction ($kind)"
    }
}

/** What the reference is behind the (i), the own target as the setting once the server keeps targets, and the chart on the whole screen. */
@Composable
private fun pageActions(code: NutrientCode, store: NutrientStore, editTarget: () -> Unit, openChart: () -> Unit): HLTabHeaderActions {
    val series = store.dailyByCode[code]
    val target = store.personalTarget(code)
    return HLTabHeaderActions(
        listOfNotNull(
            HLTabHeaderAction.info(NutrientDetailScreen.info(code), identifier = "nutrients.detail.info"),
            if (series != null && NutrientTargetPresentation.offersTargets(store.targetsSupported, target)) {
                HLTabHeaderAction.settings(localizedString(if (target == null) "nutrients.target.set" else "nutrients.target.edit"), "nutrients.detail.personalTarget.edit", action = editTarget)
            } else {
                null
            },
            if (series != null && NutrientDetailSeries.stats(series.days) != null) {
                HLTabHeaderAction.fullScreen(localizedString("timeline.fullChart.open"), "nutrients.detail.fullscreen", openChart)
            } else {
                null
            },
        ),
    )
}

private fun number(value: Double): String = HLValueFormat.number(value, fractionDigits = NutrientDetailSeries.fractionDigits(value))

/** The newest day with a value need not be today, so it is named. */
@Composable
private fun LastDaySection(series: NutrientDailySeriesDTO, breakdown: NutrientLatestBreakdown) {
    val latest = series.latestNonEmptyDay
    HLSectionHeader(localizedString("nutrients.detail.section.lastDay"), rank = HLSectionRank.area)
    HLReadingHero(
        latest?.let { number(it.amount) },
        unit = NutrientDisplay.unitGlyph(series.unit),
        date = latest?.let { NutrientDetailScreen.dateText(it.day) },
        identifier = "nutrients.detail.lastDay",
        details = if (breakdown.isEmpty) null else { { NutrientSourceBreakdownView(breakdown) } },
    )
}

@Composable
private fun ReferenceSection(code: NutrientCode, series: NutrientDailySeriesDTO) {
    val reference = series.reference
    HLSectionHeader(localizedString("nutrients.detail.section.reference"), rank = HLSectionRank.area)
    HLCard {
        when {
            reference != null -> Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                HLFactRow(NutrientDetailScreen.referenceHeadline(reference), NutrientDisplay.formatted(reference.value, wireUnit = series.unit))
                ProgressView(
                    NutrientDisplay.progressFraction(series.latestNonEmptyDay?.amount ?: 0.0, reference = reference.value) ?: 0.0,
                    Modifier.testTag("nutrients.detail.progress"),
                    tint = if (reference.direction == NutrientReferenceDirection.upperGuidance) HLColor.statusWarn else HLColor.statusOK,
                )
                HLSourcesLink(MedicalSourceTopic.Nutrition, style = HLSourcesLink.Style.CaptionText(reference.source))
            }
            // The reference depends on the sex, and the profile names none.
            NutrientDisplay.missingReferenceMeansNoSex(code) -> HLEmptyNote(localizedString("nutrients.detail.reference.unknown"))
            else -> HLEmptyNote(localizedString("nutrients.detail.reference.none"))
        }
    }
}

@Composable
private fun PersonalTargetSection(series: NutrientDailySeriesDTO, target: NutrientPersonalTarget) {
    HLSectionHeader(localizedString("nutrients.detail.section.personalTarget"), rank = HLSectionRank.area)
    HLCard {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            HLFactRow(NutrientTargetPresentation.label(target.direction), NutrientDisplay.formatted(target.value, wireUnit = series.unit))
            ProgressView(
                NutrientDisplay.progressFraction(series.latestNonEmptyDay?.amount ?: 0.0, reference = target.value) ?: 0.0,
                Modifier.testTag("nutrients.detail.personalTarget.progress"),
                tint = if (target.direction == NutrientTargetDirection.limit) HLColor.statusWarn else HLColor.statusOK,
            )
        }
    }
}

@Composable
private fun WindowSection(name: String, series: NutrientDailySeriesDTO, target: NutrientPersonalTarget?, isFullscreen: Boolean, onFullscreen: (Boolean) -> Unit) {
    val stats = NutrientDetailSeries.stats(series.days) ?: return
    val unit = NutrientDisplay.unitGlyph(series.unit)
    val days = remember(series) { NutrientDetailSeries.chartDays(series.days) }
    val line = NutrientTargetPresentation.chartLine(target, series.reference)
    HLSectionHeader(localizedString("nutrients.detail.section.window %lld", if (series.windowDays > 0) series.windowDays else 30), rank = HLSectionRank.area)
    HLStatGrid(
        listOf(
            HLStatCell(localizedString("Min"), number(stats.min), unit),
            HLStatCell(localizedString("chart.stat.mean"), number(stats.mean), unit),
            HLStatCell(localizedString("Max"), number(stats.max), unit),
            HLStatCell(localizedString("chart.stat.median"), number(stats.median), unit),
        ),
    )
    val open by rememberUpdatedState { onFullscreen(true) }
    HLCard(modifier = Modifier.testTag("chart.card").hlZoomSource(HLZoomTransitionRule.chart).pointerInput(Unit) { detectTapGestures { open() } }) {
        NutrientDetailChart(days, unit, line, HLChartStyle.height(HLChartRole.side)) { open() }
    }
    Sheet(isFullscreen, { onFullscreen(false) }) {
        FullscreenChartFrame(name, hasCourse = true) { BoxWithConstraints(Modifier.fillMaxSize()) { NutrientDetailChart(days, unit, line, maxHeight, open = null) } }
    }
}

@Composable
private fun HistorySection(series: NutrientDailySeriesDTO) {
    val days = remember(series) { NutrientDetailSeries.history(series.days) }.ifEmpty { return }
    HLSectionHeader(localizedString("nutrients.detail.section.history"), rank = HLSectionRank.area)
    HLCard(layout = HLCardLayout.rows) { for (day in days) key(day.id) { HLHistoryRow(HLDateFormat.date(day.midday), NutrientDisplay.formatted(day.amount, wireUnit = series.unit)) } }
}

object NutrientTargetPresentation {
    /** One line: an amount to reach, or one to stay under. */
    data class ChartLine(val lower: Double?, val upper: Double?)

    /** The own target comes before the reference. */
    fun chartLine(personalTarget: NutrientPersonalTarget?, reference: NutrientReferenceDTO?): ChartLine? = when {
        personalTarget != null -> line(personalTarget.value, isFloor = personalTarget.direction == NutrientTargetDirection.target)
        reference != null -> line(reference.value, isFloor = reference.direction == NutrientReferenceDirection.target)
        else -> null
    }

    private fun line(value: Double, isFloor: Boolean) = if (isFloor) ChartLine(lower = value, upper = null) else ChartLine(lower = null, upper = value)

    /** Once the server has answered for targets, or one is known. */
    fun offersTargets(supported: Boolean, known: NutrientPersonalTarget?): Boolean = supported || known != null

    fun label(`for`: NutrientTargetDirection): String = when (`for`) {
        NutrientTargetDirection.target -> localized("nutrients.target.direction.target")
        NutrientTargetDirection.limit -> localized("nutrients.target.direction.limit")
    }
}

/** The part of a day its bar takes, as Swift Charts leaves it. */
private const val BAR_SHARE = 0.8f

/** A bar for each day with a value, and the target or the reference as a dashed line. */
@Composable
internal fun NutrientDetailChart(days: List<NutrientDetailSeries.Day>, unit: String, line: NutrientTargetPresentation.ChartLine?, height: Dp, open: (() -> Unit)?) {
    var selectedDate: Instant? by remember { mutableStateOf(null) }
    val selected = selectedDate?.let { date -> HLChartScrubber.nearest(date, days) { it.midday } }
    val domain = automaticDomain(days.map { it.amount } + listOfNotNull(line?.lower, line?.upper))
    val references = HLChartReferenceLines.band(line?.lower, line?.upper, unit = unit)
    val end = days.last().day.plus(1, ChronoUnit.DAYS)
    val hint = localizedString("Double-tap to open the chart full screen")
    HLChart(
        dates = days.first().day..end,
        domain = domain,
        ticks = chartTicks(domain, null, LocalDynamicTypeSize.current),
        unit = unit,
        modifier = Modifier.accessibilityChartDescriptor(chartDescriptor(days, unit)).semantics {
            if (open != null) {
                role = Role.Button
                onClick(hint) { open(); true }
            }
        },
        height = height,
        underlay = { proxy -> with(references) { Labels(proxy) } },
        overlay = { proxy ->
            val announcement = { date: Instant ->
                HLChartScrubber.nearest(date, days) { it.midday }?.let { "${HLDateFormat.date(it.midday)}, ${NutrientDisplay.formatted(it.amount, wireUnit = unit)}" }
            }
            Box(Modifier.fillMaxSize().hlChartScrub(selectedDate, proxy, { selectedDate = it }, announcement)) {
                if (selected != null) {
                    with(HLChartScrubber) {
                        HLScrubCallout(HLDateFormat.date(selected.midday), number(selected.amount), Modifier.align(Alignment.TopStart).overSelection(proxy, selected.midday), unit = unit)
                    }
                }
            }
        },
    ) { proxy ->
        // Before the bars, so the line runs under them.
        with(references) { draw(proxy) }
        val width = (proxy.x(days.first().day.plus(1, ChronoUnit.DAYS)) - proxy.x(days.first().day)) * BAR_SHARE
        for (day in days) {
            val top = proxy.y(day.amount)
            drawRect(HLChartTints.series, Offset(proxy.x(day.midday) - width / 2, top), Size(width, proxy.y(0.0) - top))
        }
        if (selected != null) with(HLChartScrubber) { drawSelection(proxy, selected.midday, selected.amount) }
    }
}

private fun chartDescriptor(days: List<NutrientDetailSeries.Day>, unit: String) = HLChartAX.singleSeries(
    title = localized("nutrients.detail.chart.a11y"),
    summary = "",
    xAxisTitle = localized("Date"),
    yAxisTitle = unit,
    seriesName = localized("nutrients.detail.chart.a11y"),
    points = days.mapIndexed { index, day -> HLChartAX.Point(index.toDouble(), day.amount, HLDateFormat.date(day.midday)) },
    yValueLabel = { NutrientDisplay.formatted(it, wireUnit = unit) },
)

// omitted: t_value_8e37: names of the marks for Audio Graphs of iOS; the chart speaks its own description
// inlined: unit, lastDaySection, referenceSection, referenceProgress, personalTargetSection, windowSection, historySection, spoken: the functions above
// inlined: hlPushedPageHead, hlRefresh: HLNavigationPage and HlPullToRefresh
