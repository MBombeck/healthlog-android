package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable

/** Of a blood pressure the systolic half. */
val Measurement.primaryValue: Double
    get() = value.primaryComponent

/** Without a range nothing is wrong. */
fun Measurement.severity(against: EffectiveRange?): Severity {
    if (against == null) return Severity.ok
    val v = primaryValue
    return when {
        against.criticalLow?.let { v < it } == true || against.criticalHigh?.let { v > it } == true -> Severity.critical
        against.warnLow?.let { v < it } == true || against.warnHigh?.let { v > it } == true -> Severity.warning
        else -> Severity.ok
    }
}

enum class Severity(override val rawValue: String) : RawRepresentable {
    ok("ok"),
    warning("warning"),
    critical("critical"),
}
