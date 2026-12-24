package dev.healthlog.android.screens.mood

import dev.healthlog.android.models.MoodAnalyticsEnrichment
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.ScoredMood
import dev.healthlog.android.models.TrendDirection
import dev.healthlog.android.models.scored
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.swiftInt
import java.time.Instant
import kotlin.math.abs

/** What the analysis says about a stretch of moods. Calculated, without a page or a request. */
data class MoodInsights(
    /** One mean per day, the oldest first. Everything else is read from it. */
    val dailyAverages: List<MoodDailyAverage>,
    val latestScore: Int?,
    val mean: Double?,
    val avg30: Double?,
    /** The slopes are the server's. */
    val slope7: Double?,
    val slope30: Double?,
    val slope90: Double?,
    /** The 30 days before the last 30. */
    val avg30PriorPeriod: Double?,
    val tagDeltas: List<MoodTagDelta>,
    val entryCount: Int,
    val dayCount: Int,
    /** The server's, over 30 days, else over 7. */
    val trendDirection: TrendDirection? = null,
) {
    companion object {
        val empty = MoodInsights(
            dailyAverages = emptyList(),
            latestScore = null,
            mean = null,
            avg30 = null,
            slope7 = null,
            slope30 = null,
            slope90 = null,
            avg30PriorPeriod = null,
            tagDeltas = emptyList(),
            entryCount = 0,
            dayCount = 0,
        )

        fun compute(
            entries: List<MoodEntry>,
            now: Instant = HLClock.now(),
            calendar: Calendar = Calendar.current,
            enrichment: MoodAnalyticsEnrichment? = null,
            windowDays: Int? = null,
        ): MoodInsights {
            if (entries.isEmpty()) return empty
            val daily = enrichment?.dailyAverages(calendar, windowDays, now) ?: makeDailyAverages(entries, calendar)
            return MoodInsights(
                dailyAverages = daily,
                // The latest level with a name; a newer one without says nothing.
                latestScore = MoodEntry.scored(entries).maxByOrNull { it.entry.recordedAt }?.score,
                mean = daily.takeIf { it.isNotEmpty() }?.map { it.average }?.average(),
                avg30 = windowedMean(daily, fromDaysAgo = 30, toDaysAgo = 0, now, calendar),
                slope7 = enrichment?.slope7,
                slope30 = enrichment?.slope30,
                slope90 = enrichment?.slope90,
                avg30PriorPeriod = enrichment?.avg30LastMonth ?: windowedMean(daily, fromDaysAgo = 60, toDaysAgo = 30, now, calendar),
                tagDeltas = makeTagDeltas(entries),
                entryCount = entries.size,
                dayCount = daily.size,
                trendDirection = enrichment?.let { if (it.slope30 != null) it.direction30 else it.direction7 },
            )
        }

        fun makeDailyAverages(entries: List<MoodEntry>, calendar: Calendar): List<MoodDailyAverage> = MoodEntry.scored(entries)
            .groupBy({ calendar.startOfDay(it.entry.recordedAt) }, ScoredMood::score)
            .map { (day, scores) -> MoodDailyAverage(day, average = scores.sum().toDouble() / scores.size, sampleCount = scores.size) }
            .sortedBy { it.day }

        /** From the first day up to the last one, which is not counted itself. */
        private fun windowedMean(daily: List<MoodDailyAverage>, fromDaysAgo: Int, toDaysAgo: Int, now: Instant, calendar: Calendar): Double? {
            val today = calendar.startOfDay(now)
            val lowerBound = calendar.dateByAddingDays(-fromDaysAgo, to = today)
            val upperBound = calendar.dateByAddingDays(-toDaysAgo, to = today)
            return daily.filter { it.day >= lowerBound && it.day < upperBound }.takeIf { it.isNotEmpty() }?.map { it.average }?.average()
        }

        /** The tags in a person's own words that go with a clearly other mood: at least three entries, at least 0.3 points. */
        fun makeTagDeltas(entries: List<MoodEntry>): List<MoodTagDelta> {
            val scored = MoodEntry.scored(entries)
            if (scored.isEmpty()) return emptyList()
            val overall = scored.sumOf { it.score }.toDouble() / scored.size
            val buckets = mutableMapOf<String, MutableList<Int>>()
            for ((entry, score) in scored) {
                for (tag in entry.tags) if (!tag.startsWith("note:")) buckets.getOrPut(tag) { mutableListOf() } += score
            }
            return buckets.mapNotNull { (tag, scores) ->
                if (scores.size < 3) return@mapNotNull null
                val average = scores.sum().toDouble() / scores.size
                val delta = average - overall
                if (abs(delta) < 0.3) null else MoodTagDelta(tag, average, delta, scores.size)
            }.sortedWith(compareByDescending<MoodTagDelta> { abs(it.delta) }.thenByDescending { it.count }.thenBy { it.tag })
        }
    }
}

/** The mean of one day. */
data class MoodDailyAverage(
    /** Its first moment. */
    val day: Instant,
    /** 1 to 5. */
    val average: Double,
    val sampleCount: Int,
) {
    val id: Instant
        get() = day
}

/** The mood on entries with a tag against all entries. */
data class MoodTagDelta(val tag: String, val average: Double, val delta: Double, val count: Int) {
    val id: String
        get() = tag
    val isPositive: Boolean
        get() = delta >= 0
}

/** The days of the server as the spine, cut to the period. Null when it has none. */
fun MoodAnalyticsEnrichment.dailyAverages(calendar: Calendar, windowDays: Int?, now: Instant): List<MoodDailyAverage>? {
    if (days.isEmpty()) return null
    val cutoff = windowDays?.let { calendar.dateByAddingDays(-it, to = calendar.startOfDay(now)) }
    return days.mapNotNull { day ->
        val parts = day.date.splitOmittingEmpty('-').mapNotNull { it.swiftInt() }
        if (parts.size != 3 || !day.score.isFinite()) return@mapNotNull null
        val date = calendar.date(year = parts[0], month = parts[1], day = parts[2])
        if (cutoff != null && date < cutoff) null else MoodDailyAverage(date, average = day.score, sampleCount = day.samples)
    }.sortedBy { it.day }
}
