package dev.healthlog.android.screens.timeline

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.models.TimelineBucket
import dev.healthlog.android.models.TimelineItem
import dev.healthlog.android.models.TimelineLaneKey
import dev.healthlog.android.models.TimelineRead
import kotlin.math.ceil

/** One line with what its row says beside it. */
data class TimelineValueRow(
    val track: TimelineValueTrack,
    val title: String,
    /** The newest value in the window as text, null without one. */
    val latest: String?,
    /** The direction of the last step, in words for TalkBack. */
    val trend: String?,
    val color: Color,
) {
    val id: String
        get() = track.id
}

/**
 * Everything the board draws, built once for each answer, choice and window. The
 * chosen day is no part of it: picking one redraws the band and the summary, never the rows.
 */
data class TimelineBoardContent(
    val window: TimelineWindow,
    val today: Int,
    val bucket: TimelineBucket,
    val lanes: List<TimelineLaneTrack>,
    val values: List<TimelineValueRow>,
) {
    val isEmpty: Boolean
        get() = lanes.isEmpty() && values.all { it.track.isEmpty }

    companion object {
        fun make(
            read: TimelineRead,
            window: TimelineWindow,
            today: Int,
            chosenValues: List<String>,
            hiddenLanes: Set<TimelineLaneKey>,
            wording: TimelineWording,
        ): TimelineBoardContent {
            val words: (TimelineItem) -> String = wording::words
            return TimelineBoardContent(
                window = window,
                today = today,
                bucket = read.bucket,
                lanes = TimelineLaneTrack.tracks(read, window, today, hidden = hiddenLanes, words = words),
                values = chosenValues.mapNotNull { key ->
                    val track = track(key, read, window) ?: return@mapNotNull null
                    TimelineValueRow(
                        track = track,
                        title = wording.title(forValue = key),
                        latest = track.latest?.let { wording.value(it.value, key = key) },
                        trend = wording.trend(track.trend),
                        color = TimelinePalette.color(forValue = key),
                    )
                },
            )
        }

        /** Null for a key the server left out: a marker that was deleted, an area that is off. */
        fun track(`for`: String, read: TimelineRead, window: TimelineWindow): TimelineValueTrack? = when {
            `for`.startsWith("lab:") -> read.labSeries.firstOrNull { it.key == `for` }?.let { TimelineValueTrack.labTrack(it, window) }
            `for`.startsWith("symptom:") -> read.symptomSeries.firstOrNull { it.key == `for` }?.let {
                TimelineValueTrack.meanTrack(key = `for`, TimelineValueSource.symptom, unit = null, points = it.points, bucket = read.bucket, window = window)
            }
            else -> read.series.firstOrNull { it.key == `for` }?.let {
                TimelineValueTrack.meanTrack(key = `for`, TimelineValueSource.measurement, unit = it.unit, points = it.points, bucket = read.bucket, window = window)
            }
        }
    }
}

/** The measures of the rows. */
data class TimelineDensity(
    val laneRow: Dp,
    val valuePlot: Dp,
    val valueRow: Dp,
    val labelColumn: Dp?,
    val rowPadding: Dp,
    /** In a card; without one the board runs from edge to edge. */
    val card: Boolean = true,
    /** The plot of a line whose name stands above its track. */
    val stackedPlot: Dp = TimelineMetrics.valuePlotHeight,
    /** Fitted to a height with the text size already in it (the full chart): the rows do not grow with the text a second time. */
    val isFitted: Boolean = false,
    /** Name and number on one line in the column of names: rows too low for two. */
    val oneLineNames: Boolean = false,
) {
    /** Grown with the text: a row of a bar keeps its name above the bar at every size, a row of a value its name and value. */
    fun scaled(`for`: DynamicTypeSize): TimelineDensity {
        val extra = nameLineHeight(`for`) - nameLineHeight(DynamicTypeSize.large)
        return if (extra <= 0.dp || isFitted) this else copy(laneRow = laneRow + extra, valueRow = valueRow + extra * 2)
    }

    companion object {
        val regular = TimelineDensity(
            laneRow = TimelineMetrics.laneRowHeight, valuePlot = TimelineMetrics.valuePlotHeight, valueRow = TimelineMetrics.boardValueRowHeight,
            labelColumn = null, rowPadding = HLSpace.xs,
        )

        /** A phone held across has about 400 points of height: lower rows and a narrower column, so the lanes and the first lines fit at once. */
        val short = TimelineDensity(laneRow = 22.dp, valuePlot = 26.dp, valueRow = 32.dp, labelColumn = 128.dp, rowPadding = 0.dp, card = false)

        fun forHeight(height: Dp): TimelineDensity = if (height > 0.dp && height < 480.dp) short else regular

        /** The line height of the small names on the bars at a text size. */
        fun nameLineHeight(size: DynamicTypeSize): Dp {
            val points = when (size) {
                DynamicTypeSize.xSmall, DynamicTypeSize.small, DynamicTypeSize.medium, DynamicTypeSize.large -> 11
                DynamicTypeSize.xLarge -> 13
                DynamicTypeSize.xxLarge -> 15
                DynamicTypeSize.xxxLarge -> 17
                // The largest font of Android shows them at twice their size.
                DynamicTypeSize.accessibility1 -> 22
                DynamicTypeSize.accessibility2 -> 24
                DynamicTypeSize.accessibility3 -> 29
                DynamicTypeSize.accessibility4 -> 34
                DynamicTypeSize.accessibility5 -> 40
            }
            return ceil(points * 1.2).dp
        }
    }
}

/** The fixed measures of the rows. */
object TimelineMetrics {
    /** The names above the plot. */
    val axisHeight: Dp = 24.dp

    /** One bar: its name above a thin line. */
    val laneRowHeight: Dp = 30.dp

    /** The plot of one line. */
    val valuePlotHeight: Dp = 40.dp

    /** A line on the board, name and value beside the plot. */
    val boardValueRowHeight: Dp = 56.dp
    val barHeight: Dp = 4.dp
}
// omitted: pageHeight: the height of the page is known before it is laid out, bars included
// omitted: bottomClearance, shortBottomClearance: HlPeriodBar keeps the page free of the bar itself
