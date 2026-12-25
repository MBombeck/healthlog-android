package dev.healthlog.android.screens.timeline

import dev.healthlog.android.models.MedicationDoseText
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineItem
import dev.healthlog.android.models.TimelineItemKind
import dev.healthlog.android.models.TimelineLaneKey
import dev.healthlog.android.models.TimelineRead

/** One bar on a lane: a stretch of days, or a gap inside one. */
data class TimelineBar(
    val id: String,
    val start: Int,
    /** The day after the last one: a bar ends where the next day begins. */
    val endExclusive: Int,
    /** It goes on: the bar ends at today with an arrow. */
    val open: Boolean,
    /** Null for a piece that repeats its neighbour. */
    val label: String?,
    /** Lies over its stretch as a gap. */
    val isPause: Boolean,
    /** Begins with a new dose: a small cut marks it. */
    val beginsWithChange: Boolean,
)

/** A single day on a lane. */
data class TimelineMark(val id: String, val day: Int, val label: String?)

/** One row of a lane. A medication has one of its own. */
data class TimelineLaneRow(
    val id: String,
    /** The name of a medication, null on the other lanes. */
    val title: String?,
    val bars: List<TimelineBar>,
    val marks: List<TimelineMark>,
)

/** A lane as the board draws it. */
data class TimelineLaneTrack(val key: TimelineLaneKey, val rows: List<TimelineLaneRow>) {
    val id: TimelineLaneKey
        get() = key

    companion object {
        /** The order of the server. */
        val order: List<TimelineLaneKey> = TimelineLaneKey.entries

        /** The lanes worth a row: sent, not hidden, with something inside the window. */
        fun tracks(
            read: TimelineRead,
            window: TimelineWindow,
            today: Int,
            hidden: Set<TimelineLaneKey>,
            words: (TimelineItem) -> String,
        ): List<TimelineLaneTrack> = order.mapNotNull { key ->
            if (key in hidden) return@mapNotNull null
            val items = read.items(of = key)
            if (items.isEmpty()) return@mapNotNull null
            val rows = if (key == TimelineLaneKey.medications) medicationRows(items, window, today) else packedRows(items, key, window, today, words)
            if (rows.isEmpty()) null else TimelineLaneTrack(key, rows)
        }

        // MARK: - Medications

        /** One row for each medication: its stretches cut at every change of the dose, pauses as gaps, single intakes and stray changes as marks. */
        fun medicationRows(items: List<TimelineItem>, window: TimelineWindow, today: Int): List<TimelineLaneRow> =
            TimelineMedicationGroup.groups(items).mapNotNull { group ->
                val bars = mutableListOf<TimelineBar>()
                // The first piece on screen carries the name, the later ones only their new dose.
                var named = false
                for (period in group.periods) {
                    group.segments(of = period).forEachIndexed { index, segment ->
                        val end = (segment.end ?: today) + 1
                        if (segment.start > window.to || end <= window.from) return@forEachIndexed
                        val dose = segment.dose?.let { MedicationDoseText.shown(it) }
                        val label = if (named) dose else listOfNotNull(group.label, dose).joinToString(" ")
                        named = true
                        bars += TimelineBar(
                            id = "${period.id}#$index",
                            start = segment.start,
                            endExclusive = maxOf(end, segment.start + 1),
                            open = segment.end == null,
                            label = label,
                            isPause = false,
                            beginsWithChange = index > 0,
                        )
                    }
                }
                for (pause in group.pauses) {
                    bars += bar(pause, today, label = null, isPause = true)?.takeIf { overlaps(it, window) } ?: continue
                }
                val marks = (group.points + group.strayDoses).mapNotNull { item ->
                    val day = TimelineDay.number(item.start)?.takeIf { window.contains(it) } ?: return@mapNotNull null
                    val text = if (item.kind == TimelineItemKind.doseChange) item.shownDose else listOfNotNull(group.label, item.shownDose).joinToString(" ")
                    TimelineMark(id = item.id, day = day, label = text)
                }
                if (bars.none { !it.isPause } && marks.isEmpty()) null
                else TimelineLaneRow(id = group.key, title = group.label, bars = bars, marks = marks)
            }

        // MARK: - Other lanes

        /** Spans in the first row whose last bar ended before them, points on one row above. */
        fun packedRows(
            items: List<TimelineItem>,
            key: TimelineLaneKey,
            window: TimelineWindow,
            today: Int,
            words: (TimelineItem) -> String,
        ): List<TimelineLaneRow> {
            val marks = mutableListOf<TimelineMark>()
            val rows = mutableListOf<MutableList<TimelineBar>>()
            for (item in items.sortedBy { it.start }) {
                if (item.isSpan) {
                    val bar = bar(item, today, label = words(item), isPause = false)?.takeIf { overlaps(it, window) } ?: continue
                    val free = rows.firstOrNull { it.last().endExclusive < bar.start }
                    if (free != null) free += bar else rows += mutableListOf(bar)
                } else {
                    val day = TimelineDay.number(item.start)?.takeIf { window.contains(it) } ?: continue
                    marks += TimelineMark(id = item.id, day = day, label = words(item))
                }
            }
            val points = if (marks.isEmpty()) emptyList() else listOf(TimelineLaneRow(id = "${key.rawValue}-points", title = null, bars = emptyList(), marks = marks))
            return points + rows.mapIndexed { index, bars -> TimelineLaneRow(id = "${key.rawValue}-$index", title = null, bars = bars, marks = emptyList()) }
        }

        private fun bar(item: TimelineItem, today: Int, label: String?, isPause: Boolean): TimelineBar? {
            val start = TimelineDay.number(item.start) ?: return null
            val last = if (item.open) today else item.end?.let { TimelineDay.number(it) } ?: start
            return TimelineBar(
                id = item.id,
                start = start,
                endExclusive = maxOf(last, start) + 1,
                open = item.open,
                label = label,
                isPause = isPause,
                beginsWithChange = false,
            )
        }

        private fun overlaps(bar: TimelineBar, window: TimelineWindow): Boolean = bar.start <= window.to && bar.endExclusive > window.from
    }
}
