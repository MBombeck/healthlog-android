package dev.healthlog.android.models

import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.swiftInt

/**
 * **Which stored rhythms the app reads only in part.**
 *
 * The server takes rules the picker has no control for: several days of the
 * month, every third day, an end date. [RRULE.parseCadence] turns each into the
 * nearest [Cadence], which is enough to place the row but not to write it back.
 */
internal fun ScheduleEntry.Companion.unreadRule(of: MedicationScheduleDTO, readAs: Cadence): String? = when (readAs) {
    // The server reads no rule beside these.
    is Cadence.OneShot, is Cadence.AsNeeded, is Cadence.Rolling -> null
    is Cadence.Cyclic -> {
        // The weeks on and off lie over a rhythm of their own.
        val inner = of.rrule ?: weekdayRule(of.daysOfWeek)
        inner?.takeUnless { RRULE.isWhole(it) && RRULE.parseCadence(it) == Cadence.Daily }
    }
    // A rule nobody could read at all.
    is Cadence.Legacy -> of.rrule
    is Cadence.Daily, is Cadence.Weekdays, is Cadence.EveryNWeeks, is Cadence.Monthly, is Cadence.EveryNMonths, is Cadence.Yearly ->
        of.rrule?.takeUnless { RRULE.isWhole(it) && hasControls(readAs) }
}

/** The old filter of weekdays as a rule; null without one. */
private fun weekdayRule(stored: String?): String? {
    val parsed = MedicationScheduleRecurrence.parse(stored)
    val days = parsed.daysOfWeek.mapNotNull { Weekday.fromRawValue(it) }.toSet()
    if (parsed.intervalWeeks > 1) return RRULE.encode(Cadence.EveryNWeeks(interval = parsed.intervalWeeks, days = days))
    return if (days.isEmpty() || days.size == Weekday.entries.size) null else RRULE.encode(Cadence.Weekdays(days))
}

/** The picker goes to 52 weeks and 12 months, and names a weekday. */
private fun hasControls(cadence: Cadence): Boolean = when (cadence) {
    is Cadence.EveryNWeeks -> cadence.interval <= 52 && cadence.days.isNotEmpty()
    is Cadence.EveryNMonths -> cadence.interval <= 12
    else -> true
}

/** True when [RRULE.parseCadence] keeps everything the rule says, so writing the cadence back gives the same rule. */
internal fun RRULE.isWhole(rrule: String): Boolean {
    val written = parseCadence(rrule)?.let(::encode) ?: return false
    return parts(rrule) == parts(written)
}

/** The properties of the rule in a form two spellings of one rule share. */
private fun parts(rrule: String): Map<String, Set<String>> {
    val parts = RRULE.parseProps(rrule).mapValues { (_, value) ->
        value.splitOmittingEmpty(',').map { it.swiftInt()?.toString() ?: it.uppercase() }.toSet()
    }
    return if (parts["INTERVAL"] == setOf("1")) parts - "INTERVAL" else parts
}
