package dev.healthlog.android.util

import java.time.DayOfWeek
import java.time.temporal.WeekFields
import java.util.Locale

/** The day a week begins with: the choice of the account, or the one of the language. The server also cuts its weeks by it. */
enum class HLWeekStart(override val rawValue: String) : RawRepresentable {
    auto("AUTO"),
    monday("MONDAY"),
    saturday("SATURDAY"),
    sunday("SUNDAY"),
    ;

    val label: String
        get() = when (this) {
            auto -> localized("settings.week_start.auto")
            monday -> localized("settings.week_start.monday")
            saturday -> localized("settings.week_start.saturday")
            sunday -> localized("settings.week_start.sunday")
        }

    /** Counted from Sunday as 1, as `Calendar` does. */
    val calendarWeekday: Int?
        get() = when (this) {
            auto -> null
            monday -> 2
            saturday -> 7
            sunday -> 1
        }
    val isoWeekday: Int
        get() = when (this) {
            auto, monday -> 1
            saturday -> 6
            sunday -> 7
        }

    companion object {
        const val defaultsKey = "hl.settings.weekStart"
        const val dayDefaultsKey = "hl.settings.weekStartDay"

        private val observedValue by lazy { ObservedDefaultsString(key = defaultsKey) }

        /** The stored choice, for views. */
        val observed: ObservedDefaultsString
            get() = observedValue

        fun calendarWeekday(isoWeekday: Int): Int? = if (isoWeekday in 1..7) isoWeekday % 7 + 1 else null

        fun stored(`in`: String?): HLWeekStart? = entries.fromRawValue(`in`)

        fun stored(defaults: UserDefaults = UserDefaults.standard): HLWeekStart? = stored(`in` = defaults.string(forKey = defaultsKey))

        /** Writes only what changed: every write wakes the views that watch it. */
        fun record(weekStart: String?, weekStartDay: Int?, defaults: UserDefaults = UserDefaults.standard) {
            val choice = stored(`in` = weekStart)
            if (defaults.string(forKey = defaultsKey) != choice?.rawValue) defaults.set(choice?.rawValue, forKey = defaultsKey)
            val day = weekStartDay?.takeIf { calendarWeekday(isoWeekday = it) != null }
            val known = if (defaults.contains(dayDefaultsKey)) defaults.integer(forKey = dayDefaultsKey) else null
            if (known != day) defaults.set(day, forKey = dayDefaultsKey)
        }

        fun record(choice: HLWeekStart, defaults: UserDefaults = UserDefaults.standard) = record(choice.rawValue, choice.isoWeekday, defaults)

        fun forget(defaults: UserDefaults = UserDefaults.standard) {
            defaults.removeObject(forKey = defaultsKey)
            defaults.removeObject(forKey = dayDefaultsKey)
        }

        /** The day the server cuts its weeks at. */
        fun bucketFirstWeekday(defaults: UserDefaults = UserDefaults.standard): Int? =
            if (defaults.contains(dayDefaultsKey)) calendarWeekday(isoWeekday = defaults.integer(forKey = dayDefaultsKey)) else null

        fun displayFirstWeekday(stored: HLWeekStart?, device: Int = deviceFirstWeekday()): Int? = stored?.let { it.calendarWeekday ?: device }

        private fun deviceFirstWeekday(): Int {
            val first: DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek
            return first.value % 7 + 1
        }

        fun weekdayOrder(first: Int): List<Int> = List(7) { (first - 1 + it) % 7 + 1 }

        fun rowIndex(of: Int, first: Int): Int = Math.floorMod(of - first, 7)

        fun rotated(symbols: List<String>, first: Int): List<String> = if (symbols.size == 7) weekdayOrder(first).map { symbols[it - 1] } else symbols
    }
}

// omitted: bucketCalendar: `Calendar` here holds no first weekday; whoever cuts weeks takes bucketFirstWeekday
