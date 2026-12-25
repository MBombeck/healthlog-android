package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLChart
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.accessibilityChartDescriptor
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.monotonePath
import dev.healthlog.android.designsystem.stage
import dev.healthlog.android.models.SleepNightOverlayLine
import dev.healthlog.android.models.SleepSession
import dev.healthlog.android.models.SleepStage
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.repositories.series
import java.time.Instant

/** The stages of a night, one lane for each, with the chosen lines of the night over them. */
@Composable
internal fun SleepHypnogramChart(session: SleepSession, lines: List<SleepNightOverlayLine>, label: String) {
    val segments = SleepHypnogramLayout.positionedSegments(session)
    val lanes = SleepHypnogramScreen.orderedStages(segments)
    // One more on top for the time in bed.
    val laneCount = lanes.size + 1
    val names = (0 until laneCount).map { localizedString(SleepHypnogramScreen.laneStage(it, lanes).displayKey) }
    val colors = SleepStage.entries.associateWith { SleepHypnogramScreen.color(it) }
    val series = HLChartTints.series
    val marks = SleepNightOverlayMarks.marks(lines, laneCount)
    HLChart(
        dates = session.start..session.end,
        domain = 0.0..laneCount.toDouble(),
        ticks = (0 until laneCount).map { it + 0.5 },
        unit = "",
        modifier = Modifier.accessibilityChartDescriptor(SleepHypnogramAX.descriptor(session)).semantics { contentDescription = label },
        label = { names.getOrElse(it.toInt()) { "" } },
        timeZone = SleepHypnogramScreen.displayZone(session),
        showsHours = true,
        showsValueLines = false,
    ) { proxy ->
        fun lane(stage: SleepStage, position: Double, from: Instant, to: Instant) {
            val top = proxy.y(position + 1)
            val left = proxy.x(from)
            drawRect(colors.getValue(stage), Offset(left, top), Size(proxy.x(to) - left, proxy.y(position) - top))
        }
        lane(SleepStage.inBed, (laneCount - 1).toDouble(), session.start, session.end)
        for (segment in segments) lane(segment.stage, SleepHypnogramScreen.lanePosition(segment.stage, lanes), segment.start, segment.end)
        for (run in marks.groupBy { it.series }.values) {
            val places = run.map { Offset(proxy.x(it.at), proxy.y(it.y)) }
            drawPath(monotonePath(places), series, style = SleepNightOverlayStyle.stroke(run.first().slot, HLChartStyle.lineWidth.toPx()))
        }
    }
}
