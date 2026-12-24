package dev.healthlog.android.repositories

import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.ServerMoodLevel
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.RawRepresentable
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Where an entry came from, as the server filters it. */
enum class MoodEntrySource(override val rawValue: String) : RawRepresentable {
    manual("MANUAL"),

    /** Nothing writes it any more; old entries keep it. */
    moodlog("MOODLOG"),
    web("WEB"),
    telegram("TELEGRAM"),
    daylio("DAYLIO"),

    /** Answered from a reminder. */
    notification("NOTIFICATION"),
    ;

    val id: String
        get() = rawValue
}

/** One page of the history. */
class MoodHistoryQuery(
    val from: String? = null,
    val to: String? = null,
    val mood: ServerMoodLevel? = null,
    val source: MoodEntrySource? = null,
    limit: Int = 25,
    offset: Int = 0,
) {
    /** The server takes no more than 500. */
    val limit: Int = limit.coerceIn(1, 500)
    val offset: Int = maxOf(offset, 0)

    internal val queryItems: List<Pair<String, String>>
        get() = buildList {
            from?.let { add("from" to it) }
            to?.let { add("to" to it) }
            mood?.let { add("mood" to it.rawValue) }
            source?.let { add("source" to it.rawValue) }
            add("limit" to "$limit")
            add("offset" to "$offset")
            add("sortBy" to "moodLoggedAt")
            add("sortDir" to "desc")
        }

    /** The days are the account's, so an entry is placed there too. */
    fun matches(entry: MoodEntry, calendar: Calendar = ProfileDay.calendar(ProfileDay.timeZone)): Boolean {
        if (mood != null && entry.mood != mood) return false
        if (source != null && entry.source?.uppercase(Locale.ROOT) != source.rawValue) return false
        val lower = from?.let { ProfileDay.startOfDay(forKey = it, timeZone = calendar.timeZone) }
        if (lower != null && entry.recordedAt < lower) return false
        val upper = to?.let { ProfileDay.startOfDay(forKey = it, timeZone = calendar.timeZone) }
        return upper == null || entry.recordedAt < calendar.dateByAddingDays(1, to = upper)
    }
}

enum class MoodHistoryPeriod(override val rawValue: String) : RawRepresentable {
    all("all"),
    last7Days("last7Days"),
    last30Days("last30Days"),
    last90Days("last90Days"),
    lastYear("lastYear"),
    custom("custom"),
    ;

    val id: String
        get() = rawValue
}

/** What is chosen above the history. Swift changes it in place and has `reset()`; here a new one is the empty one. */
data class MoodHistoryFilter(
    val period: MoodHistoryPeriod = MoodHistoryPeriod.all,
    val customFrom: String? = null,
    val customTo: String? = null,
    val mood: ServerMoodLevel? = null,
    val source: MoodEntrySource? = null,
) {
    /** The last days are the account's last days. */
    fun query(limit: Int, offset: Int, now: Instant = HLClock.now(), calendar: Calendar = ProfileDay.calendar(ProfileDay.timeZone)): MoodHistoryQuery {
        val (from, to) = when (period) {
            MoodHistoryPeriod.all -> null to null
            MoodHistoryPeriod.custom ->
                if (customFrom != null && customTo != null && customFrom > customTo) customTo to customFrom else customFrom to customTo
            MoodHistoryPeriod.last7Days -> trailingBounds(7, now, calendar)
            MoodHistoryPeriod.last30Days -> trailingBounds(30, now, calendar)
            MoodHistoryPeriod.last90Days -> trailingBounds(90, now, calendar)
            MoodHistoryPeriod.lastYear -> trailingBounds(365, now, calendar)
        }
        return MoodHistoryQuery(from = from, to = to, mood = mood, source = source, limit = limit, offset = offset)
    }

    /** From the first to the last day, both counted. */
    data class CustomRange(val from: String, val to: String)

    companion object {
        /** What the custom period opens with: 30 days up to today. */
        fun defaultCustomRange(now: Instant = HLClock.now(), timeZone: ZoneId = ProfileDay.timeZone): CustomRange {
            val today = ProfileDay.key(now, timeZone)
            return CustomRange(from = ProfileDay.key(today, addingDays = -29), to = today)
        }

        private fun trailingBounds(days: Int, now: Instant, calendar: Calendar): Pair<String, String> {
            val today = ProfileDay.key(now, calendar.timeZone)
            return ProfileDay.key(today, addingDays = -(days - 1)) to today
        }
    }
}
// omitted: reset: `MoodHistoryFilter()` is the empty filter, a data class is not changed in place
