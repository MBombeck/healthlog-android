package dev.healthlog.android.screens.dashboard.tiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSparkline
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTileHeaderRow
import dev.healthlog.android.designsystem.HLTileSparkline
import dev.healthlog.android.designsystem.HlNumericChange
import dev.healthlog.android.designsystem.RangeBand
import dev.healthlog.android.designsystem.RangeBandRow
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TrendChip
import dev.healthlog.android.designsystem.ViewThatFits
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.foregroundStyle
import dev.healthlog.android.designsystem.hlCardSurface
import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricSeriesProjection
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.models.styled
import dev.healthlog.android.models.unitSuffix
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.emDashPlaceholder
import dev.healthlog.android.util.localized

/** One metric on the start page: heading, value, course and what stands under it. */
data class HLDashboardTile(
    val metric: DashboardMetric,
    val size: Size = Size.compact,
    /** The same readings the page of the metric shows, so the tile never says "no data" where the page has some. */
    val dataState: MetricDataState = MetricDataState.Unknown,
    val liveTodayStepsOverride: Double? = null,
    /** In the units of the server. */
    val avg7: Double? = null,
    val avg30: Double? = null,
    val targetBand: RangeBand? = null,
    val trendVerdicts: TileTrendVerdicts = TileTrendVerdicts.none,
    val deviation: DashboardTileDeviation = DashboardTileDeviation.none,
    val units: UnitPreferences = UnitPreferences.standard,
) {
    enum class Size {
        compact,

        /** One place of the closed row: title, value, unit and course. */
        row,
    }

    val display: MetricDisplay
        get() = MetricDisplay.of(metric, dataState, liveTodayStepsOverride = liveTodayStepsOverride, units = units)

    /** An empty tile's dash says "no data" already, so only a reason is written out. */
    fun contextLine(display: MetricDisplay): String? {
        val reason = (dataState as? MetricDataState.Empty)?.reason
        return if (reason is EmptyReason.OutsideRange || reason is EmptyReason.SourceFiltered) display.secondaryLine
        else display.secondaryLine.takeUnless { display.isEmptyForDisplay }
    }

    val sparklineValues: List<Double>
        get() = resolveSparklineValues(metric.sparkline, dataState, metric.kind)

    val hasAverages: Boolean
        get() = avg7 != null || avg30 != null

    fun formatScalar(latest: Double): String =
        if (!latest.isFinite()) emDashPlaceholder
        else MetricValueFormatter.account(latest, kind = metric.kind, units = units) { MetricValueFormatter.styled(it, metric.kind.descriptor.formatStyle) }

    private fun formattedAverage(value: Double?): String = value?.let(::formatScalar) ?: emDashPlaceholder

    /** "7 T 72,4 · 30 T 72,8", each mean in the colour of its band. */
    val averagesText: AnnotatedString
        get() {
            val text = localized("7d %@ · 30d %@", formattedAverage(avg7), formattedAverage(avg30))
            return buildAnnotatedString {
                append(text)
                var cursor = 0
                for ((value, verdict) in listOf(avg7 to deviation.avg7, avg30 to deviation.avg30)) {
                    val average = formattedAverage(value)
                    val start = text.indexOf(average, cursor).takeIf { it >= 0 } ?: continue
                    cursor = start + average.length
                    verdict?.band?.let { addStyle(SpanStyle(color = it.color), start, cursor) }
                }
            }
        }

    fun spokenLabel(display: MetricDisplay = this.display): String {
        val title = metric.kind.descriptor.title
        if (display.isEmptyForDisplay) {
            val outside = (dataState as? MetricDataState.Empty)?.reason as? EmptyReason.OutsideRange ?: return localized("%@: No data yet", title)
            return localized("%@: Last measurement %lld days ago", title, MetricDisplay.daysSince(outside.latestAt, HLClock.now(), Calendar.current))
        }
        val trend = (trendVerdicts.trend(metric).spokenDirection ?: localized("Trend unknown")) + metric.spokenVerdictSuffix(trendVerdicts)
        val context = contextLine(display)?.let { " $it." }.orEmpty()
        return "$title: ${display.valueText} ${metric.unitSuffix(units)}. $trend.$context$deviationSpokenClause$statsSpokenClause"
    }

    private val deviationSpokenClause: String
        get() = deviation.line?.let { " $it." }.orEmpty()

    private val statsSpokenClause: String
        get() {
            val parts = listOfNotNull(
                avg7?.let { localized("7-day avg %@", formatScalar(it)) },
                avg30?.let { localized("30-day avg %@", formatScalar(it)) },
                targetBand?.let { RangeBand.spokenShare(it.pctInRange) },
            )
            return if (parts.isEmpty()) "" else " ${parts.joinToString(". ")}."
        }

    companion object {
        /** No course beside a dash: it would claim values the tile cannot name. */
        fun drawnSparkline(values: List<Double>, valueText: String, isEmpty: Boolean): List<Double> =
            if (isEmpty || valueText == emDashPlaceholder) emptyList() else values

        /** The course with more points of the two, the summary's or the readings' own. A line needs two. */
        fun resolveSparklineValues(summarySparkline: List<Double>, dataState: MetricDataState, kind: MetricKind): List<Double> {
            val projected = (dataState as? MetricDataState.Ready)?.let { MetricSeriesProjection.project(it.samples, kind = kind) }.orEmpty()
            return if (projected.size >= 2 && projected.size > summarySparkline.size) projected else summarySparkline
        }
    }
}

@Composable
fun HLDashboardTile(tile: HLDashboardTile, modifier: Modifier = Modifier) {
    val display = tile.display
    val kind = tile.metric.kind
    val spoken = tile.spokenLabel(display)
    val tag = "tile.${kind.rawValue}.${if (tile.sparklineValues.size >= 2) "withChart" else "noChart"}"
    val course = HLDashboardTile.drawnSparkline(tile.sparklineValues, valueText = display.valueText, isEmpty = display.isEmptyForDisplay)
    val said = modifier.clearAndSetSemantics {
        contentDescription = spoken
        testTag = tag
    }
    val header = @Composable {
        HLTileHeaderRow(kind.descriptor.sfSymbol, kind.descriptor.titleCompact) { TrendChip(tile.trendVerdicts.trend(tile.metric), mode = tile.trendVerdicts.mode(tile.metric)) }
    }
    val deviationLine = @Composable {
        if (!display.isEmptyForDisplay) tile.deviation.line?.let { Text(it, HLTextRole.rowSubtitle, status = tile.deviation.lineBand?.color ?: HLText.secondary, lineLimit = 2) }
    }
    when (tile.size) {
        HLDashboardTile.Size.row -> HLRowTile(said, course) {
            header()
            // The unit under every value, so the values of a row share a line.
            Column {
                TileValue(display.valueText, display.isEmptyForDisplay)
                TileUnit(tile.metric.unitSuffix(tile.units))
            }
            display.totalDay?.let { Text(it, HLTextRole.rowSubtitle, lineLimit = 2) }
            deviationLine()
        }
        HLDashboardTile.Size.compact -> HLCard(modifier = said) {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                header()
                ViewThatFits(
                    forms = listOf(
                        {
                            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                                TileValue(display.valueText, display.isEmptyForDisplay, Modifier.alignByBaseline())
                                TileUnit(tile.metric.unitSuffix(tile.units), Modifier.alignByBaseline())
                            }
                        },
                        {
                            Column {
                                TileValue(display.valueText, display.isEmptyForDisplay)
                                TileUnit(tile.metric.unitSuffix(tile.units))
                            }
                        },
                    ),
                )
                TileCourse(course)
                val context = tile.contextLine(display)
                val showsAverages = !display.isEmptyForDisplay && tile.hasAverages
                context?.let { Text(it, HLTextRole.rowSubtitle, lineLimit = 2) }
                if (showsAverages) {
                    Text(tile.averagesText, font = HLTextRole.rowSubtitle.font.monospacedDigit(), foregroundStyle = HLText.secondary, lineLimit = 1, minimumScaleFactor = 0.8f)
                }
                deviationLine()
                // A tile with nothing to add is as tall as its neighbours.
                if (context == null && !showsAverages) Text(" ", HLTextRole.rowSubtitle)
                if (!display.isEmptyForDisplay) tile.targetBand?.let { RangeBandRow(it) }
            }
        }
    }
}

/** A tile of the closed row: [content] at the top, the course at the foot, so the courses of a row stand on one line. */
@Composable
internal fun HLRowTile(modifier: Modifier, course: List<Double>, content: @Composable () -> Unit) =
    Column(modifier.fillMaxWidth().hlCardSurface().padding(HLLayout.cardInset), Arrangement.SpaceBetween) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) { content() }
        Box(Modifier.padding(top = HLSpace.sm)) { TileCourse(course) }
    }

@Composable
internal fun TileValue(text: String, isEmpty: Boolean = false, modifier: Modifier = Modifier) = HlNumericChange(text, modifier) {
    Text(it, HLTextRole.tileValue, status = if (isEmpty) HLText.tertiary else HLText.primary, lineLimit = 1, minimumScaleFactor = 0.75f)
}

@Composable
internal fun TileUnit(text: String, modifier: Modifier = Modifier) = Text(text, HLTextRole.valueUnit, modifier, lineLimit = 1)

/** The course of every tile in the same quiet grey. */
@Composable
internal fun TileCourse(values: List<Double>, tint: Color = HLText.tertiary) = HLTileSparkline(values) { HLSparkline(values, tint = tint) }

// omitted: wide: no caller on either side
// omitted: matchedNamespace: the number does not fly into the page here
// inlined: headerRow, valueRow, wrappingValueRow, valueText, unitText, metaLines, contextText, deviationLineIfAny, deviationLine, averagesRow, averagesAttributed, sparklineRow: HLDashboardTile
// inlined: formattedValueText: MetricDisplay.valueText
// inlined: snappy 0.25, hlAnimation: HlNumericChange rolls the digits
// omitted: t_double_tap_to_open_detail_view_a4b0: TalkBack says by itself that a tap opens something
// inlined: t_trend_rising_d27a, t_trend_falling_ef7d, t_trend_stable_5b69: TrendIndicator.spokenDirection
