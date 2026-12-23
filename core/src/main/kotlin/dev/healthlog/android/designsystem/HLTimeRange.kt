package dev.healthlog.android.designsystem

import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.localized
import java.time.Instant

/** What a period control offers. */
interface HLRangeOption {
    val label: String
    val rangeAccessibilityLabel: String
}

/** The periods of every page with a series, in this order. From `HLRangePicker.swift`. */
enum class HLTimeRange(val rawValue: Int) : HLRangeOption {
    day(1),
    week(7),
    month(30),
    sixMonths(180),
    year(365),

    /** As far back as the server goes. */
    all(3650),
    ;

    val id: Int
        get() = rawValue

    val days: Int
        get() = rawValue

    override val label: String
        get() = when (this) {
            day -> localized("range.label.day")
            week -> localized("range.label.week")
            month -> "M"
            sixMonths -> "6M"
            year -> localized("range.label.year")
            all -> localized("range.label.all")
        }

    override val rangeAccessibilityLabel: String
        get() = when (this) {
            day -> localized("Day")
            week -> localized("Week")
            month -> localized("Month")
            sixMonths -> localized("6 months")
            year -> localized("Year")
            all -> localized("All data")
        }

    /** The first moment of the period. Null for [all]. */
    fun start(endingAt: Instant, calendar: Calendar = Calendar.current): Instant? {
        if (this == all) return null
        return calendar.dateByAddingDays(-(days - 1), to = calendar.startOfDay(endingAt))
    }

    companion object {
        val standard = month

        /** Swift: `init?(days:)`. */
        fun of(days: Int): HLTimeRange? = entries.firstOrNull { it.rawValue == days }
    }
}
