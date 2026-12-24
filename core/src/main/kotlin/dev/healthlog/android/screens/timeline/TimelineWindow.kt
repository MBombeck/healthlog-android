package dev.healthlog.android.screens.timeline

import dev.healthlog.android.designsystem.HLRangeOption
import dev.healthlog.android.models.TimelineBucket
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineZoom
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import kotlin.math.floor

/** The days the timeline shows, both ends included, as day numbers. */
data class TimelineWindow(val from: Int, val to: Int) {
    /** Days on the axis, at least one. */
    val span: Int
        get() = maxOf(1, to - from + 1)

    /** Where on the axis a moment lies, 0 at the start of [from] and 1 at the end of [to]. The middle of a day is at `fraction(day + 0.5)`. */
    fun fraction(day: Double): Double = (day - from) / span

    /** The day under a fraction of the axis, never outside of the window. */
    fun day(atFraction: Double): Int = minOf(maxOf(floor(from + atFraction * span).toInt(), from), to)

    fun contains(day: Int): Boolean = day in from..to

    /** The first day of every month inside the window, for the grid. */
    val monthStarts: List<Int>
        get() {
            val out = mutableListOf<Int>()
            var month = TimelineDay.monthStart(from)
            if (month < from) month = TimelineDay.bucketAfter(month, TimelineBucket.month)
            while (month <= to) {
                out += month
                month = TimelineDay.bucketAfter(month, TimelineBucket.month)
            }
            return out
        }

    val yearStarts: List<Int>
        get() = monthStarts.filter { TimelineDay.components(it).month == 1 }

    /**
     * [by] times closer (above 1) or farther (below 1). The day under [anchor],
     * 0 at the leading edge and 1 at the trailing one, stays where it is.
     */
    fun zoomed(by: Double, anchor: Double, maximumDays: Int, latestEnd: Int): TimelineWindow {
        if (!by.isFinite() || by <= 0) return this
        val ceiling = maxOf(minimumSpan, minOf(maximumDays, maximumSpan))
        val newSpan = minOf(maxOf((span / by).rounded().toInt(), minimumSpan), ceiling)
        val point = minOf(maxOf(anchor, 0.0), 1.0)
        val anchorDay = from + point * span
        val newFrom = (anchorDay - point * newSpan).rounded().toInt()
        return TimelineWindow(from = newFrom, to = newFrom + newSpan - 1).clamped(latestEnd)
    }

    /** Moved by [by] days, later for a positive number. */
    fun panned(by: Int, latestEnd: Int): TimelineWindow = TimelineWindow(from = from + by, to = to + by).clamped(latestEnd)

    private fun clamped(latestEnd: Int): TimelineWindow {
        if (to <= latestEnd) return this
        val shift = to - latestEnd
        return TimelineWindow(from = from - shift, to = latestEnd)
    }

    companion object {
        /** The shortest window the axis zooms to: a week. */
        const val minimumSpan = 7

        /** The longest a range can be on the server: fifteen years. */
        const val maximumSpan = 15 * 365
    }
}

/** The quick choices of the bar. A window that matches none of them is [custom], and the bar then marks no segment. */
enum class TimelinePeriod(val rawValue: String) : HLRangeOption {
    week("week"),
    month("month"),
    quarter("quarter"),
    halfYear("halfYear"),
    year("year"),
    all("all"),

    /** Zoomed or moved to. No segment of the bar. */
    custom("custom"),
    ;

    val id: String
        get() = rawValue

    override val label: String
        get() = when (this) {
            week -> localized("timeline.period.week.short")
            month -> localized("timeline.period.month.short")
            quarter -> localized("timeline.period.quarter.short")
            halfYear -> localized("timeline.period.halfYear.short")
            year -> localized("timeline.period.year.short")
            all, custom -> localized("timeline.period.all.short")
        }

    override val rangeAccessibilityLabel: String
        get() = when (this) {
            week -> localized("timeline.period.week")
            month -> localized("timeline.period.month")
            quarter -> localized("timeline.period.quarter")
            halfYear -> localized("timeline.period.halfYear")
            year -> localized("timeline.period.year")
            all -> localized("timeline.period.all")
            custom -> localized("timeline.period.custom")
        }

    /** Null for everything and for a window of one's own. */
    val days: Int?
        get() = when (this) {
            week -> 7
            month -> 30
            quarter -> 91
            halfYear -> 182
            year -> 365
            all, custom -> null
        }

    /** The span up to today and a twelfth of it as room behind, so today never stands on the edge. Everything runs from the first day of the record. */
    fun window(today: Int, dataFrom: Int?): TimelineWindow {
        val days = days
        if (days == null) {
            val first = minOf(dataFrom ?: (today - 364), today - 6)
            val span = today - first + 1
            return TimelineWindow(from = first, to = today + maxOf(1, span / 30))
        }
        val lead = maxOf(1, days / 12)
        return TimelineWindow(from = today + lead - days + 1, to = today + lead)
    }

    /** What one request names: the zoom and, for a range, its ends. */
    data class Request(val zoom: TimelineZoom, val from: String? = null, val to: String? = null)

    companion object {
        /** The segments of the bar, in order. */
        val allCases: List<TimelinePeriod> = listOf(week, month, quarter, halfYear, year, all)

        /** The page opens on three months, as the web does. */
        val standard: TimelinePeriod = quarter

        /** Everything as the zoom of the server, any other window as a range up to today at most. The server picks the bucket by its length. */
        fun request(`for`: TimelineWindow, period: TimelinePeriod, today: Int): Request {
            if (period == all) return Request(zoom = TimelineZoom.all)
            val to = minOf(`for`.to, today)
            val from = minOf(`for`.from, to)
            return Request(zoom = TimelineZoom.range, from = TimelineDay.key(from), to = TimelineDay.key(to))
        }

        /** A young record begins at its first entry, at least four weeks before today: a few days neither hide in a sliver nor stretch thin. */
        fun youngRecordWindow(window: TimelineWindow, dataFrom: Int?, today: Int): TimelineWindow {
            if (dataFrom == null || dataFrom <= window.from) return window
            val start = minOf(dataFrom, today - 27)
            return if (start > window.from) TimelineWindow(from = start, to = window.to) else window
        }
    }
}

/** The marks on the axis: the finest step that still leaves each label its room. */
enum class TimelineAxisStep {
    day,
    week,
    month,
    quarter,
    year,
    ;

    /** Days one step covers on average. */
    val averageDays: Double
        get() = when (this) {
            day -> 1.0
            week -> 7.0
            month -> 30.44
            quarter -> 91.31
            year -> 365.25
        }

    /** Points a label needs. A day or a week names day and month, which is wider than a month alone. */
    val minimumGap: Double
        get() = when (this) {
            day, week -> 58.0
            month, quarter -> 46.0
            year -> 40.0
        }

    /** The first day of every step inside the window. */
    fun starts(`in`: TimelineWindow): List<Int> {
        val out = mutableListOf<Int>()
        var day = first(onOrAfter = `in`.from)
        while (day <= `in`.to) {
            out += day
            day = next(after = day)
        }
        return out
    }

    private fun first(onOrAfter: Int): Int {
        val start = when (this) {
            day -> onOrAfter
            week -> TimelineDay.bucketStart(onOrAfter, TimelineBucket.week)
            month -> TimelineDay.bucketStart(onOrAfter, TimelineBucket.month)
            quarter -> TimelineDay.bucketStart(onOrAfter, TimelineBucket.quarter)
            year -> TimelineDay.number(year = TimelineDay.components(onOrAfter).year, month = 1, day = 1)
        }
        return if (start < onOrAfter) next(after = start) else start
    }

    private fun next(after: Int): Int = when (this) {
        day -> after + 1
        week -> after + 7
        month -> TimelineDay.bucketAfter(after, TimelineBucket.month)
        quarter -> TimelineDay.bucketAfter(after, TimelineBucket.quarter)
        year -> TimelineDay.number(year = TimelineDay.components(after).year + 1, month = 1, day = 1)
    }

    companion object {
        /** The finest step whose marks stand far enough apart at [width] points. */
        fun step(window: TimelineWindow, width: Double): TimelineAxisStep {
            if (width <= 0) return year
            val pointsPerDay = width / window.span
            return entries.firstOrNull { it.averageDays * pointsPerDay >= it.minimumGap } ?: year
        }
    }
}

/** How the timeline lays itself out at the width it measured. */
enum class TimelineLayoutStyle {
    /** The names above each track, the plot from edge to edge. */
    stacked,

    /** A column of names on the left, every track at one glance. */
    board,
    ;

    companion object {
        /** The board needs room for its names and for a quarter in weeks. */
        const val boardMinimumWidth = 600.0

        /** At the large text sizes a column of names would leave no room for the plot. */
        fun style(width: Double, isAccessibilitySize: Boolean = false): TimelineLayoutStyle =
            if (width >= boardMinimumWidth && !isAccessibilitySize) board else stacked

        /** A quarter of the width, between 180 and 240. */
        fun labelColumnWidth(width: Double): Double = minOf(240.0, maxOf(180.0, width * 0.22))
    }
}
