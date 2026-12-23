package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import kotlin.math.ceil

/**
 * From how many days of supply on the app warns: the trigger the web and the
 * push of the server use, `max(floor, lead + one dose interval)`. A weekly
 * injection warns before its last dose, a daily tablet with the default lead of
 * 10 days at 11.
 *
 * A server that lists `medication.low-stock-trigger` sends the trigger itself;
 * then nothing is computed here, and its null means that nothing warns.
 */
object MedicationLowStockTrigger {
    /** The lead nobody set, as on the server. */
    const val defaultLeadDays = 10

    /** Null when the alert is off. */
    fun triggerDays(
        `for`: Medication,
        floor: Int?,
        accountLeadDays: Int?,
        serverTriggerOffered: Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.lowStockTrigger),
    ): Int? {
        if (serverTriggerOffered) return `for`.lowStockTriggerDays
        val floor = floor ?: return null
        val lead = `for`.reorderLeadDays ?: accountLeadDays ?: defaultLeadDays
        val interval = cadenceIntervalDays(`for`.schedule.entries) ?: return floor
        return maxOf(floor, lead + interval)
    }

    /** One dose interval in whole days, null where nothing is taken on a cadence. */
    fun cadenceIntervalDays(entries: List<ScheduleEntry>): Int? {
        val perDay = entries.fold(0.0) { sum, entry -> sum + dosesPerDay(entry) }
        if (perDay <= 0) return null
        return ceil(1 / perDay).toInt()
    }

    /** Roughly how many doses a day one row stands for. */
    fun dosesPerDay(entry: ScheduleEntry): Double {
        val times = maxOf(1, entry.effectiveTimes.size).toDouble()
        return when (val cadence = entry.cadence) {
            is Cadence.AsNeeded, is Cadence.OneShot -> 0.0
            is Cadence.Daily -> times
            is Cadence.Weekdays -> times * maxOf(1, cadence.days.size).toDouble() / 7
            is Cadence.EveryNWeeks -> times * maxOf(1, cadence.days.size).toDouble() / (7 * maxOf(1, cadence.interval)).toDouble()
            is Cadence.Monthly -> times / 30
            is Cadence.EveryNMonths -> times / (30 * maxOf(1, cadence.interval)).toDouble()
            is Cadence.Yearly -> times / 365
            is Cadence.Rolling -> times / maxOf(1, cadence.intervalDays).toDouble()
            // Doses only in the weeks on; without a week off every day.
            is Cadence.Cyclic ->
                if (cadence.weeksOn <= 0 || cadence.weeksOff <= 0) {
                    times
                } else {
                    times * cadence.weeksOn.toDouble() / (cadence.weeksOn + cadence.weeksOff).toDouble()
                }
            is Cadence.Legacy -> {
                val perWeek = (cadence.days?.let { if (it.isEmpty()) 7 else it.size } ?: 7).toDouble()
                times * perWeek / (7 * maxOf(1, cadence.intervalWeeks)).toDouble()
            }
        }
    }
}
