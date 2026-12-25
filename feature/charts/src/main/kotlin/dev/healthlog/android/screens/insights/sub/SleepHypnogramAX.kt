package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.size
import dev.healthlog.android.designsystem.AXChartDescriptor
import dev.healthlog.android.designsystem.AXDataPoint
import dev.healthlog.android.designsystem.AXDataSeriesDescriptor
import dev.healthlog.android.designsystem.AXNumericDataAxisDescriptor
import dev.healthlog.android.designsystem.stage
import dev.healthlog.android.models.SleepSegment
import dev.healthlog.android.models.SleepSession
import dev.healthlog.android.models.SleepStage
import dev.healthlog.android.repositories.series
import dev.healthlog.android.repositories.summary
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant

/** The night for a screen reader: each stretch with its stage and its times. */
object SleepHypnogramAX {
    fun orderedSegments(session: SleepSession): List<SleepSegment> = SleepHypnogramLayout.positionedSegments(session).sortedBy { it.start }

    fun descriptor(session: SleepSession): AXChartDescriptor {
        val segments = orderedSegments(session)
        val zone = SleepHypnogramScreen.displayZone(session)
        fun clock(date: Instant) = SleepHypnogramScreen.clock(date, zone)
        fun middle(segment: SleepSegment) = segment.start.timeIntervalSince(session.start) + segment.end.timeIntervalSince(segment.start) / 2
        return AXChartDescriptor(
            title = localized("sleep.hypnogram.title"),
            summary = localized("sleep.hypnogram.a11y.summary %lld %@ %@", segments.size, clock(session.start), clock(session.end)),
            xAxis = AXNumericDataAxisDescriptor(localized("sleep.hypnogram.a11y.axis.time"), 0.0..maxOf(1.0, session.end.timeIntervalSince(session.start))) { value ->
                val segment = segments.firstOrNull { middle(it) == value }
                when {
                    segment != null -> localized("sleep.hypnogram.a11y.segment %@ %@ %@", localized(segment.stage.displayKey), clock(segment.start), clock(segment.end))
                    value.isFinite() -> clock(session.start.plusMillis((value * 1000).toLong()))
                    else -> ""
                }
            },
            yAxis = AXNumericDataAxisDescriptor(localized("sleep.hypnogram.a11y.axis.stage"), 0.0..5.0) { value ->
                SleepStage.entries.firstOrNull { value.isFinite() && it.depthRank == value.rounded().toInt() }?.let { localized(it.displayKey) }.orEmpty()
            },
            series = listOf(
                AXDataSeriesDescriptor(localized("sleep.hypnogram.a11y.series"), isContinuous = false, dataPoints = segments.map { AXDataPoint(middle(it), it.stage.depthRank.toDouble()) }),
            ),
        )
    }
}
