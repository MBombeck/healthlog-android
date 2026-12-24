package dev.healthlog.android.services.personalrecords

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.PersonalRecordDTO
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.LocalDate

/** The best day and the longest row of days, from the daily numbers of a year. */
object StreakComputer {
    data class KindConfig(val metricType: String, val streakThreshold: Double, val unit: String, val idPrefix: String)

    val canonicalConfigs: Map<MetricKind, KindConfig> = mapOf(
        MetricKind.steps to KindConfig(metricType = "ACTIVITY_STEPS", streakThreshold = 10_000.0, unit = "steps", idPrefix = "client.steps"),
    )

    fun derive(
        points: List<SeriesPoint>,
        kind: MetricKind,
        userId: String,
        now: Instant,
        calendar: Calendar = Calendar.current,
    ): List<PersonalRecordDTO> {
        val config = canonicalConfigs[kind] ?: return emptyList()
        val dailyTotals = dailyTotals(from = points, calendar = calendar)
        return listOfNotNull(
            bestDayRecord(dailyTotals, config, userId, now),
            longestStreakRecord(dailyTotals, config, userId, now, calendar),
        )
    }

    data class DailyTotal(val day: Instant, val value: Double, val sourceId: String?)

    /**
     * One row a day, the oldest first. A day without anything is no day. A total
     * says which day of the account it is of; read by its moment alone, as on
     * iOS 1.7, it slips a day back on a phone west of the account.
     */
    fun dailyTotals(from: List<SeriesPoint>, calendar: Calendar): List<DailyTotal> = from
        .groupBy { point -> point.dayKey?.let(::localDay)?.let { calendar.date(it.year, it.monthValue, it.dayOfMonth) } ?: calendar.startOfDay(point.at) }
        .map { (day, points) -> DailyTotal(day = day, value = points.fold(0.0) { sum, point -> sum + point.value }, sourceId = points.first().id) }
        .filter { it.value > 0 }
        .sortedBy { it.day }

    private fun localDay(key: String): LocalDate? = tryOrNull { LocalDate.parse(key) }

    /** The first of several equal ones, as `max(by:)` finds it. */
    fun bestDayRecord(dailyTotals: List<DailyTotal>, config: KindConfig, userId: String, now: Instant): PersonalRecordDTO? {
        val best = dailyTotals.maxByOrNull { it.value } ?: return null
        return record(
            config, userId, now,
            id = "best", slot = localized("records.bestDay.slot"), value = best.value, unit = config.unit, achievedAt = best.day,
            sourceMeasurementId = best.sourceId, externalId = null,
        )
    }

    /** Two days at least. Of two rows of the same length the older one stays. */
    fun longestStreakRecord(
        dailyTotals: List<DailyTotal>,
        config: KindConfig,
        userId: String,
        now: Instant,
        calendar: Calendar,
    ): PersonalRecordDTO? {
        val runs = mutableListOf<MutableList<Instant>>()
        for (total in dailyTotals.filter { it.value >= config.streakThreshold }) {
            val run = runs.lastOrNull()
            if (run != null && calendar.isDate(calendar.dateByAddingDays(1, to = run.last()), inSameDayAs = total.day)) run += total.day
            else runs += mutableListOf(total.day)
        }
        val longest = runs.maxByOrNull { it.size }?.takeIf { it.size >= 2 } ?: return null
        val threshold = HLNumberFormat.decimal(config.streakThreshold, fractionDigits = 0)
        return record(
            config, userId, now,
            id = "streak", slot = localized("records.streak.slot %@ %lld", threshold, longest.size), value = longest.size.toDouble(),
            unit = localized("records.streak.unit"), achievedAt = longest.last(), sourceMeasurementId = null,
            externalId = "streak:${calendar.day(longest.first())}..${calendar.day(longest.last())}",
        )
    }

    private fun record(
        config: KindConfig,
        userId: String,
        now: Instant,
        id: String,
        slot: String,
        value: Double,
        unit: String,
        achievedAt: Instant,
        sourceMeasurementId: String?,
        externalId: String?,
    ) = PersonalRecordDTO(
        id = "${config.idPrefix}.$id",
        userId = userId,
        metricType = config.metricType,
        metricSlot = slot,
        direction = PersonalRecordDTO.Direction.max,
        value = value,
        unit = unit,
        achievedAt = achievedAt,
        sourceMeasurementId = sourceMeasurementId,
        source = "HEALTHLOG_CLIENT",
        externalId = externalId,
        createdAt = now,
    )
}

// inlined: dateRangeKey, formatThreshold: in longestStreakRecord
