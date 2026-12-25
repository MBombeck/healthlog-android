package dev.healthlog.android.screens.dashboard.tiles

import androidx.compose.runtime.key
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricKindDescriptor
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.models.formattedPrimary
import dev.healthlog.android.models.isCumulative
import dev.healthlog.android.models.primaryValue
import dev.healthlog.android.models.styled
import dev.healthlog.android.models.unitSuffix
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.emDashPlaceholder
import dev.healthlog.android.util.localized
import java.time.Instant

/**
 * What a tile shows right now, from its summary and its readings. The readings
 * win once they are there, so tile and page never disagree on "no data".
 */
data class MetricDisplay(
    val valueText: String,
    val secondaryLine: String?,
    /** The day a total belongs to when it is not today's. Every place that prints the figure prints this with it. */
    val totalDay: String?,
    val isEmptyForDisplay: Boolean,
    val unitSuffix: String,
) {
    data class DayTotal(val value: Double, /** Null for a card without a date. */ val day: Instant?)

    companion object {
        /** From this many days on a reading says how old it is. */
        const val recencyHintThresholdDays = 7

        fun of(
            metric: DashboardMetric,
            dataState: MetricDataState,
            now: Instant = HLClock.now(),
            calendar: Calendar = Calendar.current,
            liveTodayStepsOverride: Double? = null,
            units: UnitPreferences = UnitPreferences.standard,
        ): MetricDisplay {
            val unit = metric.unitSuffix(units)
            if (metric.kind.isCumulative) {
                val live = liveTodayStepsOverride.takeIf { metric.kind == MetricKind.steps }
                dayTotal(metric, dataState, live, now, calendar)?.let { total ->
                    val day = total.day?.let { dayName(it, now, calendar) }
                    return MetricDisplay(formatScalar(total.value, metric.kind, units), secondaryLine = day, totalDay = day, isEmptyForDisplay = false, unit)
                }
            }
            val isPair = metric.kind.descriptor.formatStyle == MetricKindDescriptor.FormatStyle.bloodPressureCompound
            fun empty(line: String?) = MetricDisplay(emDashPlaceholder, line, totalDay = null, isEmptyForDisplay = true, unit)
            return when (dataState) {
                is MetricDataState.Ready -> {
                    // Half a blood pressure is none.
                    if (isPair && metric.secondaryValue == null) return empty(localized("No data yet"))
                    val value = dataState.latest.value
                    MetricDisplay(
                        valueText = when {
                            !isPair -> formatScalar(dataState.latest.primaryValue, metric.kind, units)
                            value is MeasurementValue.BloodPressure -> MetricValueFormatter.formatBloodPressure(value.systolic, value.diastolic, units)
                            else -> emDashPlaceholder
                        },
                        secondaryLine = recencyLine(dataState.latest.recordedAt, now, calendar),
                        totalDay = null,
                        isEmptyForDisplay = false,
                        unit,
                    )
                }
                is MetricDataState.Empty -> empty(
                    when (val reason = dataState.reason) {
                        EmptyReason.NoData -> localized("No data yet")
                        is EmptyReason.OutsideRange -> localized("Last measurement %lld days ago", daysSince(reason.latestAt, now, calendar))
                        EmptyReason.SourceFiltered -> localized("No measurements for the selected source")
                    },
                )
                MetricDataState.Unknown, MetricDataState.Loading -> {
                    if (isPair && !metric.hasDisplayableBloodPressureSnapshot) return empty(localized("No data yet"))
                    MetricDisplay(metric.formattedPrimary(units), secondaryLine = null, totalDay = null, isEmptyForDisplay = metric.latestValue == null, unit)
                }
            }
        }

        private fun formatScalar(latest: Double, kind: MetricKind, units: UnitPreferences): String =
            if (!latest.isFinite()) emDashPlaceholder
            else MetricValueFormatter.account(latest, kind = kind, units = units) { MetricValueFormatter.styled(it, kind.descriptor.formatStyle) }

        /** Never negative: a clock ahead of ours is today. */
        internal fun daysSince(at: Instant, now: Instant, calendar: Calendar): Int = calendar.days(from = at, to = now).coerceAtLeast(0)

        fun recencyLine(latestAt: Instant, now: Instant = HLClock.now(), calendar: Calendar = Calendar.current): String? {
            val days = daysSince(latestAt, now, calendar)
            return if (days >= recencyHintThresholdDays) localized("Last measurement %lld days ago", days) else null
        }

        /**
         * The figure of a kind that counts per day: this phone's own count of
         * today unless the server counts today from elsewhere, else today's
         * rows, else the last day that has any. An empty today is not zero.
         */
        fun dayTotal(metric: DashboardMetric, dataState: MetricDataState, liveToday: Double?, now: Instant, calendar: Calendar): DayTotal? = when (dataState) {
            is MetricDataState.Empty -> null
            is MetricDataState.Ready -> liveTodaySteps(liveToday, dataState.samples, now, calendar)?.let { DayTotal(it, now) }
                ?: listOf(now, dataState.latest.recordedAt).firstNotNullOfOrNull { day -> total(dataState.samples, day, calendar)?.let { DayTotal(it, day) } }
                ?: DayTotal(dataState.latest.primaryValue, dataState.latest.recordedAt)
            MetricDataState.Unknown, MetricDataState.Loading ->
                liveToday?.let { DayTotal(it, now) } ?: metric.latestValue?.let { DayTotal(it, metric.updatedAt) }
        }

        /** Null when the server's total of today comes from another source: that one still stands tomorrow. */
        fun liveTodaySteps(live: Double?, samples: List<Measurement>, now: Instant = HLClock.now(), calendar: Calendar = Calendar.current): Double? {
            val today = "day:${CalendarDate.key(forPicked = now, calendar = calendar)}"
            return live.takeUnless { samples.any { it.id == today && it.source != MeasurementSource.appleHealth } }
        }

        /** "Yesterday" or a date, null for today. Whole calendar days. */
        fun dayName(day: Instant, now: Instant, calendar: Calendar): String? = when {
            calendar.isDate(day, inSameDayAs = now) -> null
            calendar.isDate(day, inSameDayAs = calendar.dateByAddingDays(-1, calendar.startOfDay(now))) -> localized("Yesterday")
            else -> HLDateFormat.dayMonth(day, relativeTo = now, calendar = calendar)
        }

        fun cumulativeTodaySum(samples: List<Measurement>, now: Instant = HLClock.now(), calendar: Calendar = Calendar.current): Double? = total(samples, now, calendar)

        /** One source and never the sum of several: two devices write the same day. The largest stands, a tie goes by the name. */
        fun total(of: List<Measurement>, on: Instant, calendar: Calendar): Double? =
            of.filter { calendar.isDate(it.recordedAt, inSameDayAs = on) }
                .groupBy { it.source.rawValue }
                .map { (source, rows) -> source to rows.sumOf { it.primaryValue } }
                .sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy { it.first })
                .firstOrNull()?.second
    }
}
