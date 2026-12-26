package dev.healthlog.android.models

import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.swiftInt
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import kotlinx.serialization.Serializable

/** The server's word for the kind of schedule. */
@Serializable(with = ScheduleTypeSerializer::class)
enum class ScheduleType(override val rawValue: String) : RawRepresentable {
    /** Calendar, rolling and the old weekday rows. */
    scheduled("SCHEDULED"),

    /** As needed: nothing is due, doses can still be logged. */
    prn("PRN"),

    /** Weeks on, weeks off. */
    cyclic("CYCLIC"),

    /** A tag this app does not know. The fields decide, as for [scheduled]. Never sent. */
    unknown("__UNKNOWN__"),
    ;

    companion object
}

/** The shape of a recurrence. Times, grace and labels sit on the [ScheduleEntry]. */
@Serializable
sealed interface Cadence {
    @Serializable
    data object Daily : Cadence

    @Serializable
    data class Weekdays(val days: Set<Weekday>) : Cadence

    @Serializable
    data class EveryNWeeks(val interval: Int, val days: Set<Weekday>) : Cadence

    @Serializable
    data class Monthly(val day: Int) : Cadence

    @Serializable
    data class EveryNMonths(val interval: Int, val day: Int) : Cadence

    @Serializable
    data class Yearly(val month: Int, val day: Int) : Cadence

    /** Counts anew from every dose taken. */
    @Serializable
    data class Rolling(val intervalDays: Int) : Cadence

    @Serializable
    data object OneShot : Cadence

    /** Nothing is ever due. */
    @Serializable
    data object AsNeeded : Cadence

    /** Every day of an on-week; the phase counts from the medication's start day. */
    @Serializable
    data class Cyclic(val weeksOn: Int, val weeksOff: Int) : Cadence

    /** From the `daysOfWeek` text. No days means every day. */
    @Serializable
    data class Legacy(val days: Set<Weekday>?, val intervalWeeks: Int) : Cadence

    /** Whether there are days without a dose. */
    val isWeeklyOrLowerFrequency: Boolean
        get() = when (this) {
            is Daily -> false
            // All seven days are a daily plan.
            is Legacy -> intervalWeeks > 1 || (days != null && days.isNotEmpty() && days.size < 7)
            is Weekdays, is EveryNWeeks, is Monthly, is EveryNMonths, is Yearly,
            is Rolling, is OneShot, is AsNeeded, is Cyclic,
            -> true
        }
}

/** The part of RFC 5545 the wizard writes: FREQ, INTERVAL, BYDAY, BYMONTHDAY, BYMONTH. */
object RRULE {
    val weekdayTokens: Map<Weekday, String> = mapOf(
        Weekday.sun to "SU", Weekday.mon to "MO", Weekday.tue to "TU", Weekday.wed to "WE",
        Weekday.thu to "TH", Weekday.fri to "FR", Weekday.sat to "SA",
    )

    private val tokenToWeekday: Map<String, Weekday> = weekdayTokens.entries.associate { it.value to it.key }

    /** Null for a rule it does not know, the caller then falls back to the weekdays. */
    fun parseCadence(rrule: String): Cadence? {
        val props = parseProps(rrule)
        val freq = props["FREQ"] ?: return null
        val interval = props["INTERVAL"]?.swiftInt() ?: 1
        return when (freq) {
            "DAILY" -> Cadence.Daily
            "WEEKLY" -> {
                val days = parseByDay(props["BYDAY"])
                if (interval > 1) return Cadence.EveryNWeeks(interval = maxOf(1, interval), days = days)
                // Weekly without a day is every day.
                if (days.isEmpty()) Cadence.Daily else Cadence.Weekdays(days)
            }
            "MONTHLY" -> {
                val day = firstNumber(props["BYMONTHDAY"])
                if (interval > 1) return Cadence.EveryNMonths(interval = maxOf(1, interval), day = clampDayOfMonth(day))
                Cadence.Monthly(day = clampDayOfMonth(day))
            }
            "YEARLY" -> {
                val month = firstNumber(props["BYMONTH"])
                val day = firstNumber(props["BYMONTHDAY"])
                Cadence.Yearly(month = month.coerceIn(1, 12), day = clampDayOfMonth(day))
            }
            else -> null
        }
    }

    private fun firstNumber(value: String?): Int = value?.splitOmittingEmpty(',')?.firstOrNull()?.swiftInt() ?: 1

    /** Null for the kinds that travel in fields of their own. */
    fun encode(cadence: Cadence): String? = when (cadence) {
        is Cadence.Daily -> "FREQ=DAILY"
        is Cadence.Weekdays -> "FREQ=WEEKLY;BYDAY=${encodeByDay(cadence.days)}"
        is Cadence.EveryNWeeks -> {
            val base = "FREQ=WEEKLY;INTERVAL=${maxOf(1, cadence.interval)}"
            if (cadence.days.isEmpty()) base else "$base;BYDAY=${encodeByDay(cadence.days)}"
        }
        is Cadence.Monthly -> "FREQ=MONTHLY;BYMONTHDAY=${clampDayOfMonth(cadence.day)}"
        is Cadence.EveryNMonths ->
            "FREQ=MONTHLY;INTERVAL=${maxOf(1, cadence.interval)};BYMONTHDAY=${clampDayOfMonth(cadence.day)}"
        is Cadence.Yearly ->
            "FREQ=YEARLY;BYMONTH=${cadence.month.coerceIn(1, 12)};BYMONTHDAY=${clampDayOfMonth(cadence.day)}"
        is Cadence.Rolling, is Cadence.OneShot, is Cadence.Legacy, is Cadence.AsNeeded, is Cadence.Cyclic -> null
    }

    /** `KEY=VALUE` pairs, with or without the `RRULE:` in front. */
    internal fun parseProps(rrule: String): Map<String, String> {
        var body = rrule.trimmingWhitespacesAndNewlines()
        if (body.startsWith("RRULE:")) body = body.substringAfter(':')
        val result = mutableMapOf<String, String>()
        for (pair in body.splitOmittingEmpty(';')) {
            val kv = pair.splitOmittingEmpty('=', maxSplits = 1)
            if (kv.size != 2) continue
            result[kv[0].uppercase()] = kv[1]
        }
        return result
    }

    internal fun parseByDay(value: String?): Set<Weekday> {
        if (value.isNullOrEmpty()) return emptySet()
        return value.splitOmittingEmpty(',').mapNotNull { tokenToWeekday[it.uppercase()] }.toSet()
    }

    /** Monday first, the order of the wizard. */
    internal fun encodeByDay(days: Set<Weekday>): String {
        val order = listOf(Weekday.mon, Weekday.tue, Weekday.wed, Weekday.thu, Weekday.fri, Weekday.sat, Weekday.sun)
        return order.filter { it in days }.mapNotNull { weekdayTokens[it] }.joinToString(",")
    }

    private fun clampDayOfMonth(day: Int): Int = day.coerceIn(1, 31)
}

/** One schedule row in the app's own terms, nothing of it lost. */
@Serializable
data class ScheduleEntry(
    val cadence: Cadence,
    val timesOfDay: List<TimeOfDay>,
    val reminderGraceMinutes: Int? = null,
    val label: String? = null,
    val dose: String? = null,
    /** Kept for the grace: without a number of minutes the span of the window counts, where there is a single time. */
    val windowStart: TimeOfDay,
    val windowEnd: TimeOfDay? = null,
    /** Kept so an edit can send them back. */
    val doseWindows: List<MedicationDoseWindowDTO>? = null,
    /** The person's choice, null means "as the medication". Editing reads this one. */
    val unitsPerDose: Double? = null,
    /** What the server made of it. Showing and the supply read this one. */
    val resolvedUnitsPerDose: Double? = null,
    /**
     * The rule of the row where [cadence] keeps only part of it ("the 1st and
     * the 15th" reads as the 1st), else null. Such a rhythm is shown from this
     * rule and never written anew from [cadence]: the part the app cannot read
     * would be gone. See `ScheduleEntry+UnreadRule.kt`.
     */
    val unreadRule: String? = null,
) {
    val effectiveTimes: List<TimeOfDay>
        get() = timesOfDay.ifEmpty { listOf(windowStart) }

    companion object {
        /** In the server's order: once, as needed, cyclic, rolling, rule, weekdays. Once is said by the medication. */
        fun fromDTO(dto: MedicationScheduleDTO, oneShot: Boolean): ScheduleEntry {
            val windowStart = TimeOfDay.parse(dto.windowStart) ?: TimeOfDay(hour = 8, minute = 0)
            val windowEnd = dto.windowEnd?.let { TimeOfDay.parse(it) }
            val times = (dto.timesOfDay ?: emptyList()).mapNotNull { TimeOfDay.parse(it) }

            val cyclic = cyclicCadence(dto)
            val rolling = dto.rollingIntervalDays
            val rule = dto.rrule?.let { RRULE.parseCadence(it) }
            val cadence: Cadence = if (oneShot) {
                Cadence.OneShot
            } else if (dto.scheduleType == ScheduleType.prn) {
                Cadence.AsNeeded
            } else if (cyclic != null) {
                // With the tag, and by its fields alone when the tag is missing.
                cyclic
            } else if (rolling != null && rolling > 0) {
                Cadence.Rolling(intervalDays = rolling)
            } else if (rule != null) {
                rule
            } else {
                val parsed = MedicationScheduleRecurrence.parse(dto.daysOfWeek)
                val days = parsed.daysOfWeek.mapNotNull { Weekday.fromRawValue(it) }.toSet()
                Cadence.Legacy(days = days.ifEmpty { null }, intervalWeeks = parsed.intervalWeeks)
            }

            return ScheduleEntry(
                cadence = cadence,
                timesOfDay = times,
                reminderGraceMinutes = dto.reminderGraceMinutes,
                label = dto.label,
                dose = dto.dose,
                windowStart = windowStart,
                windowEnd = windowEnd,
                doseWindows = dto.doseWindows,
                unitsPerDose = dto.unitsPerDose,
                resolvedUnitsPerDose = dto.resolvedUnitsPerDose,
                unreadRule = unreadRule(of = dto, readAs = cadence),
            )
        }

        /** Null without a week on: that is no cycle, and the next kind gets its turn. */
        internal fun cyclicCadence(dto: MedicationScheduleDTO): Cadence? {
            val weeksOn = dto.cyclicOnWeeks
            if (weeksOn == null || weeksOn <= 0) return null
            val weeksOff = maxOf(0, dto.cyclicOffWeeks ?: 0)
            return Cadence.Cyclic(weeksOn = weeksOn, weeksOff = weeksOff)
        }
    }
}

/**
 * All rows of a medication. [times], [weekdays] and [intervalWeeks] are the
 * flat summary older lines read; the rows themselves are [entries].
 */
@ConsistentCopyVisibility
@Serializable(with = MedicationSchedule.Serializer::class)
data class MedicationSchedule private constructor(
    val times: List<TimeOfDay>,
    val weekdays: Set<Weekday>?,
    /** Every how many weeks, 1 to 4. */
    val intervalWeeks: Int,
    val entries: List<ScheduleEntry>,
) {
    /** Whether a dose falls on [day], as far as weekdays and weeks tell. */
    fun fires(on: Instant, calendar: Calendar = Calendar.current): Boolean {
        val startOfDay = calendar.startOfDay(on)
        if (!weekdays.isNullOrEmpty()) {
            val weekday = Weekday.fromRawValue(calendar.weekday(startOfDay) - 1)
            if (weekday == null || weekday !in weekdays) return false
        }
        if (intervalWeeks <= 1) return true
        return calendar.isoWeekOfYear(startOfDay) % intervalWeeks == 0
    }

    /** Doses in `[from, to)` by [fires]. */
    fun expectedDoses(from: Instant, to: Instant, calendar: Calendar = Calendar.current): Int {
        if (times.isEmpty() || from >= to) return 0
        val endDay = calendar.startOfDay(to)
        var cursor = calendar.startOfDay(from)
        var firingDays = 0
        while (cursor < endDay) {
            if (fires(on = cursor, calendar = calendar)) firingDays += 1
            cursor = calendar.dateByAddingDays(1, to = cursor)
        }
        return firingDays * times.size
    }

    /** Doses in `[from, to]` by the engine. Right for every kind of cadence, so prefer it where there is a context. */
    fun expectedDoses(from: Instant, to: Instant, context: MedicationRecurrenceEngine.Context): Int {
        if (from >= to || entries.isEmpty()) return 0
        return entries.sumOf { MedicationRecurrenceEngine.occurrences(from..to, entry = it, context = context).size }
    }

    /** Whether there are days without a dose. All seven weekdays are a daily plan. */
    val isWeeklyCadence: Boolean
        get() {
            if (intervalWeeks > 1) return true
            val weekdays = weekdays ?: return false
            return weekdays.isNotEmpty() && weekdays.size < 7
        }

    companion object {
        /** Without times there is no row either, so nothing is ever due. */
        operator fun invoke(times: List<TimeOfDay>, weekdays: Set<Weekday>? = null, intervalWeeks: Int = 1): MedicationSchedule {
            val clampedInterval = intervalWeeks.coerceIn(1, 4)
            val cadence: Cadence = if (clampedInterval > 1) {
                Cadence.Legacy(days = weekdays?.ifEmpty { null }, intervalWeeks = clampedInterval)
            } else if (!weekdays.isNullOrEmpty()) {
                Cadence.Weekdays(weekdays)
            } else {
                Cadence.Daily
            }
            val entries = if (times.isEmpty()) {
                emptyList()
            } else {
                listOf(ScheduleEntry(cadence = cadence, timesOfDay = times, windowStart = times[0]))
            }
            return MedicationSchedule(times, weekdays, clampedInterval, entries)
        }

        operator fun invoke(entries: List<ScheduleEntry>): MedicationSchedule {
            val unionedWeekdays = mutableSetOf<Weekday>()
            var maxInterval = 1
            for (entry in entries) {
                when (val cadence = entry.cadence) {
                    is Cadence.Weekdays -> unionedWeekdays += cadence.days
                    is Cadence.EveryNWeeks -> {
                        unionedWeekdays += cadence.days
                        maxInterval = maxOf(maxInterval, minOf(4, cadence.interval))
                    }
                    is Cadence.Legacy -> {
                        unionedWeekdays += cadence.days.orEmpty()
                        maxInterval = maxOf(maxInterval, minOf(4, cadence.intervalWeeks))
                    }
                    is Cadence.Daily, is Cadence.Monthly, is Cadence.EveryNMonths, is Cadence.Yearly, is Cadence.Rolling,
                    is Cadence.OneShot, is Cadence.AsNeeded, is Cadence.Cyclic,
                    -> Unit
                }
            }
            return MedicationSchedule(
                times = entries.flatMap { it.effectiveTimes }.sorted(),
                weekdays = unionedWeekdays.ifEmpty { null },
                intervalWeeks = maxInterval.coerceIn(1, 4),
                entries = entries,
            )
        }
    }

    internal object Serializer : HandWrittenCodable<MedicationSchedule>("MedicationSchedule") {
        override fun init(c: KeyedDecodingContainer): MedicationSchedule {
            val times = c.decode<List<TimeOfDay>>("times")
            val weekdays = c.decodeIfPresent<Set<Weekday>>("weekdays")
            val intervalWeeks = c.decodeIfPresent<Int>("intervalWeeks") ?: 1
            val entries = c.decodeIfPresent<List<ScheduleEntry>>("entries")
            if (!entries.isNullOrEmpty()) return MedicationSchedule(entries = entries)
            return MedicationSchedule(times = times, weekdays = weekdays, intervalWeeks = intervalWeeks)
        }

        override fun encode(value: MedicationSchedule, c: KeyedEncodingContainer) {
            c.encode(value.times, "times")
            c.encodeIfPresent(value.weekdays, "weekdays")
            c.encode(value.intervalWeeks, "intervalWeeks")
            c.encode(value.entries, "entries")
        }
    }
}
