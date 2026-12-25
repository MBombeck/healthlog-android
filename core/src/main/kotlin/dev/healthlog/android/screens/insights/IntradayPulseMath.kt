package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.IntradayPulseDTO
import dev.healthlog.android.util.rounded
import java.util.Locale

/** What the curve of a day rests on. */
object IntradayPulseMath {
    /** `HH:mm` for a minute of the local day, the edge of the axis as "24:00". */
    fun minuteLabel(minute: Int): String {
        val clamped = maxOf(0, minute)
        return "%02d:%02d".format(Locale.ROOT, clamped / 60, clamped % 60)
    }

    /** The buckets without a gap between them, so no line is drawn over hours nobody measured. */
    fun runs(series: List<IntradayPulseDTO.Bucket>, bucketMinutes: Int): List<List<IntradayPulseDTO.Bucket>> {
        val width = maxOf(1, bucketMinutes)
        val result = mutableListOf<MutableList<IntradayPulseDTO.Bucket>>()
        for (bucket in series.sortedBy { it.startMinute }) {
            val current = result.lastOrNull()
            if (current != null && bucket.startMinute - current.last().startMinute == width) current += bucket else result += mutableListOf(bucket)
        }
        return result
    }

    /** The readings behind the curve, and the whole hours from the first bucket to the end of the last. */
    data class Coverage(val readingCount: Int, val hours: Int)

    /** Null when the day has no gap. */
    fun coverage(series: List<IntradayPulseDTO.Bucket>, bucketMinutes: Int): Coverage? {
        if (series.size < 2) return null
        val width = maxOf(1, bucketMinutes)
        val sorted = series.sortedBy { it.startMinute }
        if (sorted.zipWithNext().none { (previous, next) -> next.startMinute - previous.startMinute > width }) return null
        val hours = ((sorted.last().startMinute + width - sorted.first().startMinute) / 60.0).rounded().toInt()
        return Coverage(readingCount = sorted.sumOf { it.count }, hours = maxOf(1, hours))
    }
}
// inlined: formatter, dayKey, date, shift, nextDayKey: IntradayDays
