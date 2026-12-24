package dev.healthlog.android.screens.timeline

import dev.healthlog.android.models.TimelineBucket
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineItem
import dev.healthlog.android.models.TimelineLabPoint
import dev.healthlog.android.models.TimelineLane
import dev.healthlog.android.models.TimelineLaneKey
import dev.healthlog.android.models.TimelineRead
import dev.healthlog.android.models.TimelineValuePoint

/** What happened around one chosen day: every entry that touches its stretch, the mean of every line in it and the lab readings. */
data class TimelineSummary(
    val bucket: TimelineBucket,
    /** The first and the last day, both included. */
    val from: Int,
    val to: Int,
    val entries: List<Entry>,
    val values: List<Value>,
    val readings: List<Reading>,
) {
    data class Entry(val lane: TimelineLaneKey, val item: TimelineItem) {
        val id: String
            get() = "${lane.rawValue}-${item.id}"
    }

    /** One line: its mean, null when it has none here. */
    data class Value(val key: String, val mean: Double?, val count: Int) {
        val id: String
            get() = key
    }

    data class Reading(val key: String, val point: TimelineLabPoint) {
        val id: String
            get() = point.id
    }

    val isEmpty: Boolean
        get() = entries.isEmpty() && readings.isEmpty() && values.all { it.mean == null }

    companion object {
        fun make(read: TimelineRead, day: Int, today: Int, hidden: Set<TimelineLaneKey>): TimelineSummary {
            val from = TimelineDay.bucketStart(day, read.bucket)
            val to = TimelineDay.bucketAfter(from, read.bucket) - 1
            val fromKey = TimelineDay.key(from)
            val toKey = TimelineDay.key(to)
            return TimelineSummary(
                bucket = read.bucket,
                from = from,
                to = to,
                entries = entries(read.lanes.filter { it.key !in hidden }, from = fromKey, to = toKey, today = TimelineDay.key(today)),
                values = read.series.map { mean(of = it.key, it.points, from = fromKey) } +
                    read.symptomSeries.map { mean(of = it.key, it.points, from = fromKey) },
                readings = read.labSeries.flatMap { series ->
                    series.points.filter { it.date in fromKey..toKey }.map { Reading(key = series.key, point = it) }
                },
            )
        }

        private fun mean(of: String, points: List<TimelineValuePoint>, from: String): Value {
            val point = points.firstOrNull { it.t == from }
            return Value(key = of, mean = point?.mean, count = point?.count ?: 0)
        }

        /** In the order of the lanes. A span open since before the stretch is its backdrop and left out, a medication is one entry, documents stay out. */
        fun entries(lanes: List<TimelineLane>, from: String, to: String, today: String): List<Entry> =
            TimelineLaneTrack.order.filter { it != TimelineLaneKey.documents }.flatMap { key ->
                val lane = lanes.firstOrNull { it.key == key } ?: return@flatMap emptyList()
                val items = if (key == TimelineLaneKey.medications) {
                    TimelineMedicationGroup.groups(lane.items).mapNotNull { it.periodEntry(from = from, to = to, today = today) }
                } else {
                    lane.items.filter { item ->
                        val end = if (item.open) today else item.end ?: item.start
                        item.start <= to && end >= from && !(item.open && item.start < from)
                    }
                }
                items.map { Entry(lane = key, item = it) }
            }

        /** The day to show before anyone picks one: the newest inside the window, not after today, that has something to say. */
        fun latestDataDay(read: TimelineRead, window: TimelineWindow, today: Int): Int? {
            val last = minOf(window.to, today)
            val days = read.lanes.filter { it.key != TimelineLaneKey.documents }.flatMap { it.items }.mapNotNull { item ->
                val start = TimelineDay.number(item.start)?.takeIf { it <= last } ?: return@mapNotNull null
                if (item.open) start else TimelineDay.number(item.end ?: item.start)?.let { minOf(it, last) }
            } + read.series.flatMap { it.points }.mapNotNull { TimelineDay.number(it.t) } +
                read.symptomSeries.flatMap { it.points }.mapNotNull { TimelineDay.number(it.t) } +
                read.labSeries.flatMap { it.points }.mapNotNull { TimelineDay.number(it.date) }
            return days.filter { it in window.from..last }.maxOrNull()
        }
    }
}

// inlined: consider: the last line of latestDataDay
