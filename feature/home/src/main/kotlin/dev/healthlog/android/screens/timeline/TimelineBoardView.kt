package dev.healthlog.android.screens.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Capsule
import dev.healthlog.android.designsystem.Divider
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Label
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.ViewThatFits
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.textLineHeight
import dev.healthlog.android.models.TimelineBucket
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineLaneKey
import dev.healthlog.android.stores.TimelineStore
import dev.healthlog.android.util.localized
import kotlin.math.floor

/** The columns of the board: inset of the card, names, plot. */
data class TimelineBoardColumns(val inset: Dp, val label: Dp, val plot: Dp)

object TimelineBoardView {
    /** Together with the gap between names and plot they never ask for more than [width]. */
    fun boardColumns(width: Dp, density: TimelineDensity): TimelineBoardColumns {
        val inset = if (density.card) HLLayout.cardInset else 0.dp
        val inner = maxOf(0.dp, width - inset * 2)
        val label = minOf(density.labelColumn ?: TimelineLayoutStyle.labelColumnWidth(width = inner.value.toDouble()).dp, maxOf(0.dp, inner - HLSpace.md))
        return TimelineBoardColumns(inset = inset, label = label, plot = maxOf(0.dp, inner - label - HLSpace.md))
    }
}

/**
 * The lanes on top, one row for each value under them, all on one axis with its
 * grid, the line of today and the chosen stretch across every row. From 600
 * points on the names stand in a column on the left, below that each name above
 * its track.
 */
@Composable
fun TimelineBoardView(
    content: TimelineBoardContent,
    store: TimelineStore,
    wording: TimelineWording,
    modifier: Modifier = Modifier,
    density: TimelineDensity = TimelineDensity.regular,
) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val typeSize = LocalDynamicTypeSize.current
    val rows = density.scaled(`for` = typeSize)
    when (TimelineLayoutStyle.style(width = maxWidth.value.toDouble(), isAccessibilitySize = typeSize.isAccessibilitySize)) {
        TimelineLayoutStyle.board -> Board(content, store, wording, TimelineBoardView.boardColumns(maxWidth, density), density, rows)
        TimelineLayoutStyle.stacked -> Stacked(content, store, wording, maxWidth, rows)
    }
}

// MARK: - A column of names

@Composable
private fun Board(
    content: TimelineBoardContent,
    store: TimelineStore,
    wording: TimelineWording,
    columns: TimelineBoardColumns,
    density: TimelineDensity,
    rows: TimelineDensity,
) = TimelineBoardSurface(isCard = density.card) {
    val plotStart = columns.label + HLSpace.md
    Box(Modifier.fillMaxWidth()) {
        TimelineGrid(content.window, content.today, Modifier.matchParentSize().padding(start = plotStart))
        Column(Modifier.fillMaxWidth()) {
            TimelineAxis(content.window, content.today, columns.plot, Modifier.padding(start = plotStart))
            for (lane in content.lanes) {
                key(lane.key) {
                    Row(
                        Modifier.fillMaxWidth().timelineLaneAccessibility(lane, wording).padding(vertical = rows.rowPadding),
                        Arrangement.spacedBy(HLSpace.md),
                    ) {
                        TimelineLaneLabel(wording.title(forLane = lane.key), lane.key, Modifier.width(columns.label).padding(top = rows.rowPadding))
                        LaneRows(lane, content.window, columns.plot, rows)
                    }
                }
            }
            if (content.lanes.isNotEmpty() && content.values.isNotEmpty()) Divider(Modifier.padding(vertical = if (density.card) HLSpace.sm else HLSpace.xs))
            for (row in content.values) {
                key(row.id) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = rows.valueRow).timelineValueAccessibility(row),
                        Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically,
                    ) {
                        val layout = if (rows.oneLineNames) TimelineValueLabel.Layout.line else TimelineValueLabel.Layout.column
                        TimelineValueLabel(row, layout, store, wording, content.bucket, Modifier.width(columns.label))
                        ValuePlot(row, content.window, Modifier.width(columns.plot).height(rows.valuePlot))
                    }
                }
            }
        }
        TimelineSelectionLayer(store, content.window, content.bucket, columns.plot, Modifier.matchParentSize().padding(start = plotStart))
    }
}

// MARK: - The names above their tracks

/** From edge to edge: the plot runs under the margins of the page, the names stand at the margin, and a bar that runs in from before keeps its name there too. */
@Composable
private fun Stacked(content: TimelineBoardContent, store: TimelineStore, wording: TimelineWording, width: Dp, rows: TimelineDensity) {
    val margin = HLLayout.pageMargin
    val plotWidth = width + margin * 2
    Box(Modifier.width(width).wrapContentWidth(Alignment.CenterHorizontally, unbounded = true).width(plotWidth)) {
        TimelineGrid(content.window, content.today, Modifier.matchParentSize())
        Column(Modifier.width(plotWidth)) {
            TimelineAxis(content.window, content.today, plotWidth, leadingInset = margin)
            for (lane in content.lanes) {
                key(lane.key) {
                    Column(Modifier.width(plotWidth).timelineLaneAccessibility(lane, wording).padding(vertical = HLSpace.xs)) {
                        TimelineLaneLabel(wording.title(forLane = lane.key), lane.key, Modifier.padding(start = margin))
                        LaneRows(lane, content.window, plotWidth, rows, labelInset = margin)
                    }
                }
            }
            if (content.lanes.isNotEmpty() && content.values.isNotEmpty()) Divider(Modifier.padding(vertical = HLSpace.xs))
            for (row in content.values) {
                key(row.id) {
                    Column(Modifier.width(plotWidth).timelineValueAccessibility(row).padding(vertical = HLSpace.xs), Arrangement.spacedBy(HLSpace.xxs)) {
                        TimelineValueLabel(row, TimelineValueLabel.Layout.inline, store, wording, content.bucket, Modifier.padding(horizontal = margin).fillMaxWidth())
                        ValuePlot(row, content.window, Modifier.width(plotWidth).height(rows.stackedPlot))
                    }
                }
            }
        }
        TimelineSelectionLayer(store, content.window, content.bucket, plotWidth, Modifier.matchParentSize())
    }
}

// MARK: - Rows

@Composable
private fun LaneRows(lane: TimelineLaneTrack, window: TimelineWindow, plotWidth: Dp, rows: TimelineDensity, labelInset: Dp = 0.dp) = Column(Modifier.width(plotWidth)) {
    val color = TimelinePalette.color(forLane = lane.key)
    for (row in lane.rows) key(row.id) { TimelineLaneRowView(row, window, plotWidth, color, labelInset = labelInset, rowHeight = rows.laneRow) }
}

@Composable
private fun ValuePlot(row: TimelineValueRow, window: TimelineWindow, modifier: Modifier) = Box(modifier) {
    if (row.track.isEmpty) TimelineNoValueField(row.color) else TimelineValueChart(row, window)
}

// MARK: - Names

/** The name of a lane with its sign. */
@Composable
fun TimelineLaneLabel(title: String, lane: TimelineLaneKey, modifier: Modifier = Modifier) = Row(modifier, Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
    Image(TimelineWording.symbol(forLane = lane), font = Font.hlCaption.weight(Font.Weight.semibold), foregroundStyle = TimelinePalette.color(forLane = lane))
    Text(title, HLTextRole.rowTitle, Modifier.weight(1f, fill = false), lineLimit = 2)
}

object TimelineValueLabel {
    enum class Layout {
        /** In the column of names, the value below the name. */
        column,

        /** On one line above the track. */
        inline,

        /** One line in the column of names: the value at its end where both fit. */
        line,
    }

    /** What a line says at a chosen day. */
    data class Reading(
        val value: Double,
        /** The day the point stands on. */
        val day: Int,
        /** Otherwise it is the last one before the chosen stretch. */
        val isInBucket: Boolean,
    )

    /** The mean of the stretch that holds [inBucketOf], the last reading of a marker in it. */
    fun value(of: TimelineValueTrack, inBucketOf: Int, bucket: TimelineBucket): Double? = reading(of, inBucketOf, bucket)?.takeIf { it.isInBucket }?.value

    /** The point in the stretch, else the last one before it: a line never says "no value" beside a point it draws, and an older value says from when it is. */
    fun reading(of: TimelineValueTrack, at: Int, bucket: TimelineBucket): Reading? {
        val start = TimelineDay.bucketStart(at, bucket)
        val end = TimelineDay.bucketAfter(start, bucket)
        fun reading(point: TimelinePlotPoint, isInBucket: Boolean) = Reading(point.value, floor(point.day).toInt(), isInBucket)
        return of.points.lastOrNull { start <= it.day && it.day < end }?.let { reading(it, isInBucket = true) }
            ?: of.points.lastOrNull { it.day < start }?.let { reading(it, isInBucket = false) }
    }

    fun text(reading: Reading?, key: String, wording: TimelineWording): String {
        if (reading == null) return localized("timeline.values.noValue")
        val value = wording.value(reading.value, key = key)
        return if (reading.isInBucket) value else localized("timeline.values.onDay %@ %@", value, TimelineAccessibility.day(reading.day))
    }

    /** One quiet style with and without a choice, so picking a moment changes the number and not its weight. */
    val valueRole = HLTextRole.rowSubtitle
}

/** The name of a line and its newest value, or the one of the chosen stretch. */
@Composable
fun TimelineValueLabel(
    row: TimelineValueRow,
    layout: TimelineValueLabel.Layout,
    store: TimelineStore,
    wording: TimelineWording,
    bucket: TimelineBucket,
    modifier: Modifier = Modifier,
) {
    val title = @Composable { lines: Int -> Text(row.title, HLTextRole.rowTitle, lineLimit = lines, minimumScaleFactor = 0.85f) }
    val value = @Composable { ValueText(row, layout, store, wording, bucket) }
    when (layout) {
        TimelineValueLabel.Layout.column -> Row(modifier, Arrangement.spacedBy(HLSpace.sm)) {
            Tick(row.color)
            Column(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.xxs)) {
                title(2)
                value()
            }
        }
        TimelineValueLabel.Layout.line -> ViewThatFits(
            modifier,
            listOf(
                {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
                        Tick(row.color)
                        Box(Modifier.weight(1f)) { title(1) }
                        value()
                    }
                },
                {
                    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                        Tick(row.color)
                        title(1)
                    }
                },
            ),
        )
        // A long name or a large text never pushes the value away.
        TimelineValueLabel.Layout.inline -> ViewThatFits(
            modifier,
            listOf(
                {
                    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                        Tick(row.color)
                        Box(Modifier.alignByBaseline()) { title(1) }
                        Box(Modifier.alignByBaseline()) { value() }
                    }
                },
                {
                    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                            Tick(row.color)
                            title(2)
                        }
                        value()
                    }
                },
            ),
        )
    }
}

/** The colour of the line, at the middle of the first line of its name. */
@Composable
internal fun Tick(color: Color) {
    val line = textLineHeight(Font.TextStyle.subheadline)
    Box(Modifier.height(line).clearAndSetSemantics {}, Alignment.Center) { Box(Modifier.size(10.dp, 3.dp).background(color, Capsule)) }
}

@Composable
private fun ValueText(row: TimelineValueRow, layout: TimelineValueLabel.Layout, store: TimelineStore, wording: TimelineWording, bucket: TimelineBucket) {
    val day = store.selectedDay
    when {
        day != null -> Text(TimelineValueLabel.text(TimelineValueLabel.reading(row.track, at = day, bucket = bucket), row.id, wording), TimelineValueLabel.valueRole, lineLimit = 1)
        row.latest != null -> Text(row.latest, TimelineValueLabel.valueRole, lineLimit = 1)
        else -> Text(localizedString("timeline.values.noneInWindow"), HLTextRole.footnote, lineLimit = if (layout == TimelineValueLabel.Layout.column) 2 else 1)
    }
}

/** The card of the board, or none in a low window. */
@Composable
private fun TimelineBoardSurface(isCard: Boolean, content: @Composable () -> Unit) = if (isCard) HLCard { content() } else content()

/** Upright in the turned full screen, one quiet line says to turn the phone. */
@Composable
internal fun TimelineRotateHint() =
    Label(localizedString("timeline.rotateHint"), "rectangle.landscape.rotate", font = HLTextRole.note.font, foregroundStyle = HLTextRole.note.color)

// omitted: takesWidth, width: BoxWithConstraints knows the width before the first frame
// omitted: contentTransition: numbers of one line among many change at once; the summary below rolls
// inlined: showsRotateHint: TimelineRotateHint above the board, with the page
// omitted: numericText: see contentTransition
// inlined: HLSpace.md 5 of 7: the gaps between rows and groups are named once
