package dev.healthlog.android.util

/**
 * Swift: `Int(safeServer:)`. Null instead of a wrong number for NaN, infinity
 * and anything a whole number cannot hold; `toLong()` alone would turn those
 * into 0 or the largest number.
 */
fun safeServerInt(value: Double): Long? {
    if (!value.isFinite()) return null
    val rounded = value.rounded()
    // 2^63 itself does not fit, -2^63 does.
    if (rounded >= 9.223372036854775807E18 || rounded < -9.223372036854775808E18) return null
    return rounded.toLong()
}

/** What stands in place of a value that is missing or cannot be shown. */
const val emDashPlaceholder = "—"

fun Double.safeServerIntString(): String {
    val whole = safeServerInt(this) ?: return emDashPlaceholder
    return HLNumberFormat.decimal(whole.toDouble(), fractionDigits = 0)
}

/** The same with the language's grouping, which plain numbers have as well. */
val Double.safeServerGroupedIntString: String
    get() = safeServerIntString()

/** Hours as "7h 12m". */
val Double.safeServerSleepDurationHM: String
    get() {
        val rawMinutes = safeServerInt(this * 60) ?: return emDashPlaceholder
        val totalMinutes = maxOf(0, rawMinutes)
        return localized("%lldh %lldm", totalMinutes / 60, totalMinutes % 60)
    }

/** "128/82", or the placeholder for the whole pair when one half cannot be shown. */
fun safeServerBPString(systolic: Double, diastolic: Double): String {
    val sys = safeServerInt(systolic) ?: return emDashPlaceholder
    val dia = safeServerInt(diastolic) ?: return emDashPlaceholder
    return "$sys/$dia"
}
