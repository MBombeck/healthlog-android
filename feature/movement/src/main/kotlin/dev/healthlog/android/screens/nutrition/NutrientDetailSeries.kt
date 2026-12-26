package dev.healthlog.android.screens.nutrition

import androidx.compose.foundation.layout.size
import dev.healthlog.android.models.NutrientDayPointDTO
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.rounded
import java.time.Instant
import java.time.temporal.ChronoUnit

/** The days of one nutrient. The server sends every day of the window and 0 for one without a value, so 0 is "not recorded" and never an amount. */
object NutrientDetailSeries {
    /** A day with a value. */
    data class Day(
        /** `yyyy-MM-dd` */
        val id: String,
        val day: Instant,
        /** The middle of its bar. */
        val midday: Instant,
        val amount: Double,
    )

    data class Stats(val min: Double, val mean: Double, val max: Double, val median: Double)

    /** The newest first. */
    fun history(days: List<NutrientDayPointDTO>, calendar: Calendar = Calendar.current): List<Day> = chartDays(days, calendar).reversed()

    /** The oldest first. */
    fun chartDays(days: List<NutrientDayPointDTO>, calendar: Calendar = Calendar.current): List<Day> = days
        .filter { it.amount > 0 }
        .mapNotNull { point -> date(fromDayKey = point.day, calendar = calendar)?.let { start -> Day(point.day, start, start.plus(12, ChronoUnit.HOURS), point.amount) } }
        .sortedBy { it.day }

    /** Null without a day that has a value. */
    fun stats(days: List<NutrientDayPointDTO>): Stats? {
        val amounts = days.map { it.amount }.filter { it > 0 }.sorted().ifEmpty { return null }
        val middle = amounts.size / 2
        return Stats(
            min = amounts.first(),
            mean = amounts.average(),
            max = amounts.last(),
            median = if (amounts.size % 2 == 0) (amounts[middle - 1] + amounts[middle]) / 2 else amounts[middle],
        )
    }

    /** Midnight of the day on the clock of [calendar]: the 3rd stays the 3rd in every zone. */
    fun date(fromDayKey: String, calendar: Calendar = Calendar.current): Instant? =
        if (fromDayKey.length != 10) null else CalendarDate.localDay(fromDayKey, calendar)?.let { calendar.startOfDay(it) }

    /** As [NutrientDisplay.formatted] writes an amount. */
    fun fractionDigits(`for`: Double): IntRange = if (`for` < 10 && `for` != `for`.rounded()) 0..2 else 0..0
}
