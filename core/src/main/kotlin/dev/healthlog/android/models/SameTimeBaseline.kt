package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.iso8601WithFractional
import java.time.Instant

/** Today against the usual day at the same hour, one of the metrics of `GET /api/insights/derived`. */
object SameTimeBaselineMetric {
    const val id = "SAME_TIME_BASELINE"

    /** Days the server wants before it answers. */
    const val requiredHistoryDays = 14

    /** The same for a source that reports one total a day. */
    const val requiredTotalDays = 7

    /** The two forms of the answer. A server before 1.50 names none and means the first. */
    const val hourlyMode = "hourly"
    const val dailyTotalMode = "daily_total"
}

/** The four measurements that add up over a day. */
enum class SameTimeBaselineType(override val rawValue: String) : RawRepresentable {
    activitySteps("ACTIVITY_STEPS"),
    activeEnergyBurned("ACTIVE_ENERGY_BURNED"),
    walkingRunningDistance("WALKING_RUNNING_DISTANCE"),
    flightsClimbed("FLIGHTS_CLIMBED"),
    ;

    val id: String
        get() = rawValue

    /** Its name in the batch, asked for and answered by. */
    val batchToken: String
        get() = "${SameTimeBaselineMetric.id}:$rawValue"

    val metricKind: MetricKind
        get() = when (this) {
            activitySteps -> MetricKind.steps
            activeEnergyBurned -> MetricKind.activeEnergy
            walkingRunningDistance -> MetricKind.distanceWalkingRunning
            flightsClimbed -> MetricKind.flightsClimbed
        }

    companion object {
        val default: SameTimeBaselineType = activitySteps
    }
}

/** The answer hour by hour, exactly as the server works it out. */
data class SameTimeBaseline(
    val type: SameTimeBaselineType,
    val unit: String,
    val timezone: String,
    val dateKey: String,
    /** The last hour that is over, 0 to 22. */
    val asOfHour: Int,
    val todayValue: Double,
    val typicalValue: Double,
    /** The edges of the usual band. Without a band both are [typicalValue]. */
    val typicalLow: Double,
    val typicalHigh: Double,
    val delta: Double,
    /** Null when the usual total at this hour is zero. */
    val percentOfTypical: Int?,
    val band: Band,
    /** One value for each hour from 0 to [asOfHour]. */
    val todayCurve: List<Double>,
    val typicalCurve: List<Double>,
    val baselineDays: Int,
    val windowDays: Int,
) {
    enum class Band(override val rawValue: String) : RawRepresentable { below("below"), within("within"), above("above") }

    data class Point(val hour: Int, val today: Double, val typical: Double) {
        val id: Int
            get() = hour
    }

    /** An answer that breaks this is not drawn; its numbers still stand. */
    val curvesAreAligned: Boolean
        get() = todayCurve.size == asOfHour + 1 && typicalCurve.size == asOfHour + 1

    val curvePoints: List<Point>
        get() = if (curvesAreAligned) (0..asOfHour).map { Point(it, todayCurve[it], typicalCurve[it]) } else emptyList()

    /** `count` is no unit to show. */
    val displayUnit: String
        get() = if (unit == "count") type.metricKind.unit else unit

    val railItemKey: String
        get() = railItemKey(dateKey, type)

    companion object {
        /** Without the hour: the numbers of the card move through the day, waving it away holds until midnight. */
        fun railItemKey(dateKey: String, type: SameTimeBaselineType): String = "same_time_baseline:$dateKey:${type.rawValue}"
    }
}

/** Why there is no answer yet. That is the usual case for weeks, not a failure. */
sealed interface SameTimeBaselineGate {
    data class LearningUsualDay(val historyDays: Int) : SameTimeBaselineGate

    /** This account never gets readings by the hour. */
    data object NoIntradayToday : SameTimeBaselineGate
    data object DayTooYoung : SameTimeBaselineGate
    data class LearningUsualTotal(val historyDays: Int) : SameTimeBaselineGate
    data object NoTotalToday : SameTimeBaselineGate
    data object UnsupportedType : SameTimeBaselineGate
    data object NotImplemented : SameTimeBaselineGate
    data class Unknown(val raw: String) : SameTimeBaselineGate

    val reason: String
        get() = when (this) {
            is LearningUsualDay -> "learning_usual_day"
            NoIntradayToday -> "no_intraday_today"
            DayTooYoung -> "day_too_young"
            is LearningUsualTotal -> "learning_usual_total"
            NoTotalToday -> "no_total_today"
            UnsupportedType -> "unsupported_baseline_type"
            NotImplemented -> "not_implemented"
            is Unknown -> raw
        }

    companion object {
        fun of(reason: String, historyDays: Int): SameTimeBaselineGate = when (reason) {
            "learning_usual_day" -> LearningUsualDay(historyDays)
            "no_intraday_today" -> NoIntradayToday
            "day_too_young" -> DayTooYoung
            "learning_usual_total" -> LearningUsualTotal(historyDays)
            "no_total_today" -> NoTotalToday
            "unsupported_baseline_type" -> UnsupportedType
            "not_implemented" -> NotImplemented
            else -> Unknown(reason)
        }
    }
}

/** Null for another metric, for no answer yet, and when a field is missing that always comes with one. */
val DerivedMetricDTO.sameTimeBaseline: SameTimeBaseline?
    get() {
        val value = value?.takeIf { metric == SameTimeBaselineMetric.id && isOK } ?: return null
        if (value.mode != null && value.mode != SameTimeBaselineMetric.hourlyMode) return null
        return SameTimeBaseline(
            type = SameTimeBaselineType.entries.fromRawValue(value.type) ?: return null,
            unit = value.unit ?: return null,
            timezone = value.timezone ?: return null,
            dateKey = value.dateKey ?: return null,
            asOfHour = value.asOfHour ?: return null,
            todayValue = value.todayValue ?: return null,
            typicalValue = value.typicalValue ?: return null,
            typicalLow = value.typicalLow ?: return null,
            typicalHigh = value.typicalHigh ?: return null,
            delta = value.delta ?: return null,
            percentOfTypical = value.percentOfTypical,
            band = SameTimeBaseline.Band.entries.fromRawValue(value.band) ?: return null,
            todayCurve = value.todayCurve ?: return null,
            typicalCurve = value.typicalCurve ?: return null,
            baselineDays = value.baselineDays ?: return null,
            windowDays = value.windowDays ?: return null,
        )
    }

val DerivedMetricDTO.sameTimeBaselineGate: SameTimeBaselineGate?
    get() = if (metric == SameTimeBaselineMetric.id && !isOK) SameTimeBaselineGate.of(reason ?: "", coverage.historyDays) else null

/** How far the total has come against a usual full day. The day is not over, so it is a word about the total. */
enum class SameTimeDayRangeReached(override val rawValue: String) : RawRepresentable { notYet("not_yet"), within("within"), above("above") }

/** The answer for a source that reports one total a day. */
data class SameTimeDailyTotal(
    val type: SameTimeBaselineType,
    val unit: String,
    val timezone: String,
    val dateKey: String,
    val todayValue: Double,
    /** Of the full days: the middle and the quarters around it. */
    val typicalValue: Double,
    val typicalLow: Double,
    val typicalHigh: Double,
    val percentOfTypical: Int?,
    val dayRangeReached: SameTimeDayRangeReached,
    val source: String,
    val updatedAt: Instant,
    val baselineDays: Int,
    val windowDays: Int,
) {
    val displayUnit: String
        get() = if (unit == "count") type.metricKind.unit else unit
}

val DerivedMetricDTO.sameTimeDailyTotal: SameTimeDailyTotal?
    get() {
        val value = value?.takeIf { metric == SameTimeBaselineMetric.id && isOK && it.mode == SameTimeBaselineMetric.dailyTotalMode } ?: return null
        return SameTimeDailyTotal(
            type = SameTimeBaselineType.entries.fromRawValue(value.type) ?: return null,
            unit = value.unit ?: return null,
            timezone = value.timezone ?: return null,
            dateKey = value.dateKey ?: return null,
            todayValue = value.todayValue ?: return null,
            typicalValue = value.typicalValue ?: return null,
            typicalLow = value.typicalLow ?: return null,
            typicalHigh = value.typicalHigh ?: return null,
            percentOfTypical = value.percentOfTypical,
            dayRangeReached = SameTimeDayRangeReached.entries.fromRawValue(value.dayRangeReached) ?: return null,
            source = value.source?.ifEmpty { null } ?: return null,
            updatedAt = value.updatedAt?.let(::iso8601WithFractional) ?: return null,
            baselineDays = value.baselineDays ?: return null,
            windowDays = value.windowDays ?: return null,
        )
    }
