package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.size
import dev.healthlog.android.designsystem.stage
import dev.healthlog.android.models.SleepSegment
import dev.healthlog.android.models.SleepSession
import dev.healthlog.android.models.SleepStage
import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.util.timeIntervalSince
import kotlin.math.abs

/** Which stretches of a night can be drawn over time, and how its stages divide where they cannot. */
object SleepHypnogramLayout {
    private const val sharedEndTolerance = 90.0

    /** Totals written as stretches all end at the same time: that is no course. */
    fun isSummaryShaped(segments: List<SleepSegment>): Boolean {
        if (segments.size < 2) return false
        val latestEnd = segments.maxOf { it.end }
        return segments.all { abs(it.end.timeIntervalSince(latestEnd)) <= sharedEndTolerance }
    }

    fun positionedSegments(`for`: SleepSession): List<SleepSegment> = `for`.segments.mapNotNull { segment ->
        if (segment.stage == SleepStage.inBed) return@mapNotNull null
        val start = maxOf(segment.start, `for`.start)
        val end = minOf(segment.end, `for`.end)
        if (end > start) segment.copy(start = start, end = end) else null
    }

    data class DistributionItem(val stage: SleepStage, val fraction: Float)

    /** From the deepest stage up. */
    fun distribution(`for`: SleepSession): List<DistributionItem> {
        val entries = `for`.stages.entries.filter { it.key != SleepStage.inBed && it.value > 0 }.sortedByDescending { it.key.depthRank }
        val total = entries.sumOf { it.value }
        return if (total > 0) entries.map { DistributionItem(it.key, it.value.toFloat() / total) } else emptyList()
    }
}
