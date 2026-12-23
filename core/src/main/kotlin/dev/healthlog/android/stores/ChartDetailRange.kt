package dev.healthlog.android.stores

import dev.healthlog.android.designsystem.HLRangeOption
import dev.healthlog.android.util.localized

/** Swift: `ChartDetailStore.Range`. Outside of the store, because the scale needs it and the store sits in data. */
enum class ChartDetailRange(val rawValue: Int) : HLRangeOption {
    day(1),
    week(7),
    month(30),
    sixMonths(180),
    year(365),
    all(3650),
    ;

    val id: Int
        get() = rawValue

    override val label: String
        get() = when (this) {
            day -> localized("range.label.day")
            week -> "W"
            month -> "M"
            sixMonths -> "6M"
            year -> localized("range.label.year")
            all -> localized("All")
        }

    val accessibilityLabel: String
        get() = when (this) {
            day -> localized("Day")
            week -> localized("Week")
            month -> localized("Month")
            sixMonths -> localized("6 months")
            year -> localized("Year")
            all -> localized("All data")
        }

    override val rangeAccessibilityLabel: String
        get() = accessibilityLabel
}
