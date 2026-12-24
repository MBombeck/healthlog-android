package dev.healthlog.android.screens.timeline

import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineItem
import dev.healthlog.android.models.TimelineItemKind

/**
 * One medication, one row. The server sends it as several items that share a
 * group: its own span, its courses, its dose changes and its pauses. The
 * stretches it was taken are its courses, or its own span without any; each
 * change of the dose cuts the stretch it falls into, and a pause is a gap in it.
 */
data class TimelineMedicationGroup(
    val key: String,
    val label: String,
    /** The stretches it was taken, oldest first. */
    val periods: List<TimelineItem>,
    /** Taken once: a point, not a stretch. */
    val points: List<TimelineItem>,
    val pauses: List<TimelineItem>,
    /** The changes of the dose, oldest first. */
    val doses: List<TimelineItem>,
    val medication: TimelineItem?,
) {
    private val firstDay: String
        get() = (periods + points + pauses + doses).minOfOrNull { it.start } ?: ""

    /** The dose in effect: the last change on or before the day, the own dose without any change, nothing before the first. */
    fun dose(on: String): String? {
        if (doses.isEmpty()) return medication?.sub
        var dose: String? = null
        for (change in doses) {
            if (change.start > on) break
            dose = change.sub
        }
        return dose
    }

    /** The days one dose was taken. */
    data class DoseSegment(
        val start: Int,
        /** Included. Null while it goes on. */
        val end: Int?,
        val dose: String?,
        val beginsWithChange: Boolean,
    )

    /** A stretch cut at every change of the dose inside it. */
    fun segments(of: TimelineItem): List<DoseSegment> {
        val periodStart = TimelineDay.number(of.start) ?: return emptyList()
        val end = if (of.open) null else TimelineDay.number(of.end ?: of.start)
        val cuts = doses.mapNotNull { change ->
            val day = TimelineDay.number(change.start) ?: return@mapNotNull null
            if (day <= periodStart || (end != null && day > end)) null else day to change.sub
        }
        val out = mutableListOf<DoseSegment>()
        var start = periodStart
        var current = dose(on = of.start)
        var startsWithChange = doses.any { it.start == of.start }
        for ((day, sub) in cuts) {
            // Two changes on one day: the later one counts.
            if (day == start) {
                current = sub
                continue
            }
            out += DoseSegment(start = start, end = day - 1, dose = current, beginsWithChange = startsWithChange)
            start = day
            current = sub
            startsWithChange = true
        }
        out += DoseSegment(start = start, end = end, dose = current, beginsWithChange = startsWithChange)
        return out
    }

    /** Changes of the dose outside of every stretch: a mark of their own. */
    val strayDoses: List<TimelineItem>
        get() = doses.filter { change ->
            periods.none { period -> change.start >= period.start && (period.open || change.start <= (period.end ?: period.start)) }
        }

    /**
     * This medication in the summary of a period, null when nothing of it
     * happens there. A pause names it paused, a change the new dose, otherwise
     * the stretch with the dose at its end. One open since before the period
     * is its backdrop and left out.
     */
    fun periodEntry(from: String, to: String, today: String): TimelineItem? {
        fun touches(item: TimelineItem): Boolean {
            val end = if (item.open) today else item.end ?: item.start
            return item.start <= to && end >= from
        }
        pauses.lastOrNull(::touches)?.let { pause ->
            return TimelineItem(
                id = key, kind = TimelineItemKind.pause, start = pause.start, end = pause.end, open = pause.open,
                startKnown = pause.startKnown, label = label, sub = null, group = key,
            )
        }
        val stretches = (periods + points).filter(::touches).sortedBy { it.start }
        doses.lastOrNull { it.start in from..to }?.let { change ->
            val host = stretches.firstOrNull { it.start <= change.start && (it.open || (it.end ?: it.start) >= change.start) }
            return TimelineItem(
                id = key, kind = TimelineItemKind.medication, start = change.start, end = host?.end, open = host?.open ?: false,
                label = label, sub = change.sub, group = key,
            )
        }
        val last = stretches.lastOrNull()?.takeUnless { it.open && it.start < from } ?: return null
        val end = if (last.open) today else last.end ?: last.start
        return TimelineItem(
            id = key, kind = TimelineItemKind.medication, start = last.start, end = last.end, open = last.open,
            startKnown = last.startKnown, label = label, sub = dose(on = if (end < to) end else to), group = key,
        )
    }

    companion object {
        /** One group for each medication, ordered by the first day anything of it happened. */
        fun groups(items: List<TimelineItem>): List<TimelineMedicationGroup> = items.groupBy { it.group ?: it.id }.map { (key, list) ->
            val medication = list.firstOrNull { it.kind == TimelineItemKind.medication }
            val courses = list.filter { it.kind == TimelineItemKind.course }.sortedBy { it.start }
            val stretches = courses + ownStretch(medication, courses)
            TimelineMedicationGroup(
                key = key,
                label = medication?.label ?: list.first().label,
                periods = stretches.filter { it.isSpan }.sortedBy { it.start },
                points = stretches.filter { !it.isSpan }.sortedBy { it.start },
                pauses = list.filter { it.kind == TimelineItemKind.pause }.sortedBy { it.start },
                doses = list.filter { it.kind == TimelineItemKind.doseChange }.sortedBy { it.start },
                medication = medication,
            )
        }.sortedBy { it.firstDay }

        /** The own span where the courses do not say when it was taken: all of it without one, and the time since the last one ended while it is still taken. */
        private fun ownStretch(medication: TimelineItem?, courses: List<TimelineItem>): List<TimelineItem> {
            if (medication == null) return emptyList()
            if (courses.isEmpty()) return listOf(medication)
            if (!medication.open || courses.any { it.open }) return emptyList()
            val lastDay = TimelineDay.number(courses.maxOf { it.end ?: it.start }) ?: return emptyList()
            val start = TimelineDay.key(lastDay + 1)
            if (start <= medication.start) return listOf(medication)
            return listOf(medication.copy(id = "${medication.id}:since", start = start))
        }
    }
}

// inlined: byStart: `sortedBy { it.start }`
