package dev.healthlog.android.models

import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLWeekStart
import dev.healthlog.android.util.RawRepresentable
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.WeekFields
import java.util.Locale

/** A record as its card shows it: the value, the way there and what it beat. */
data class PersonalRecord(
    val id: String,
    val base: PersonalRecordDTO,
    val kind: MetricKind?,
    /** The 30 days up to the day of the record. Empty: the card shows the value alone. */
    val sparklineValues: List<Double>,
    val peakIndex: Int?,
    /** Null: the first one of its kind. */
    val previousValue: Double?,
    val bucket: TimeBucket,
    /** 0 to 1, chooses the one at the top. */
    val impressiveness: Double,
) {
    val delta: Delta?
        get() {
            val previous = previousValue ?: return null
            val raw = base.value - previous
            return Delta(absolute = raw, percent = if (previous.isFinite() && previous != 0.0) raw / previous else null)
        }

    /** [percent] is null against zero. */
    data class Delta(val absolute: Double, val percent: Double?)
}

/** The windows of the page, the newest first. */
enum class TimeBucket(override val rawValue: String) : RawRepresentable {
    week("week"),
    month("month"),
    year("year"),
    allTime("allTime"),
    ;

    val id: String
        get() = rawValue

    /** The key of its name in the catalogue. */
    val label: String
        get() = when (this) {
            allTime -> "records.bucket.allTime"
            year -> "records.bucket.year"
            month -> "records.bucket.month"
            week -> "records.bucket.week"
        }

    /** A wide window holds the narrow ones, as long as nothing began in between; see [includes] with a day. */
    fun includes(recordBucket: TimeBucket): Boolean = recordBucket <= this

    /**
     * Whether a day falls into this window. Asked of the day itself: a week can
     * begin in the old year, and iOS 1.7 shows its December under "This year".
     */
    fun includes(
        achievedAt: Instant,
        now: Instant,
        calendar: Calendar = Calendar.current,
        firstWeekday: Int = HLWeekStart.bucketFirstWeekday() ?: deviceFirstWeekday,
    ): Boolean {
        val day = calendar.day(achievedAt)
        val today = calendar.day(now)
        return when (this) {
            week -> weekStart(day, firstWeekday) == weekStart(today, firstWeekday)
            month -> day.year == today.year && day.month == today.month
            year -> day.year == today.year
            allTime -> true
        }
    }

    companion object {
        /** The narrowest window the day falls into. [firstWeekday]: 1 is Sunday, as the account cuts its weeks. */
        fun classify(
            achievedAt: Instant,
            now: Instant,
            calendar: Calendar = Calendar.current,
            firstWeekday: Int = HLWeekStart.bucketFirstWeekday() ?: deviceFirstWeekday,
        ): TimeBucket {
            val day = calendar.day(achievedAt)
            val today = calendar.day(now)
            return when {
                weekStart(day, firstWeekday) == weekStart(today, firstWeekday) -> week
                day.year == today.year && day.month == today.month -> month
                day.year == today.year -> year
                else -> allTime
            }
        }

        private fun weekStart(date: LocalDate, firstWeekday: Int) = date.minusDays(Math.floorMod(date.dayOfWeek.value % 7 + 1 - firstWeekday, 7).toLong())

        /** `Calendar.current.firstWeekday` */
        val deviceFirstWeekday: Int
            get() = WeekFields.of(Locale.getDefault()).firstDayOfWeek.value % 7 + 1
    }
}

/** The kind behind the word of the server, null for a word this app does not know. */
object MetricTypeKindResolver {
    fun kind(forMetricType: String): MetricKind? = dictionary[forMetricType.uppercase()]

    private val dictionary: Map<String, MetricKind> = mapOf(
        "WEIGHT" to MetricKind.weight,
        "BMI" to MetricKind.bmi,
        "BODY_FAT" to MetricKind.bodyFat,
        "BLOOD_PRESSURE" to MetricKind.bloodPressure,
        "BLOOD_PRESSURE_SYS" to MetricKind.bloodPressure,
        "BLOOD_PRESSURE_DIA" to MetricKind.bloodPressure,
        "BP_SYSTOLIC" to MetricKind.bloodPressure,
        "BP_DIASTOLIC" to MetricKind.bloodPressure,
        "PULSE" to MetricKind.pulse,
        "RESTING_HR" to MetricKind.restingHeartRate,
        "RESTING_HEART_RATE" to MetricKind.restingHeartRate,
        "HRV" to MetricKind.hrv,
        "HEART_RATE_VARIABILITY" to MetricKind.hrv,
        "VO2_MAX" to MetricKind.vo2Max,
        "OXYGEN_SATURATION" to MetricKind.spo2,
        "BODY_TEMPERATURE" to MetricKind.bodyTemperature,
        "ACTIVITY_STEPS" to MetricKind.steps,
        "SLEEP_DURATION" to MetricKind.sleep,
        "SLEEP_ASLEEP" to MetricKind.sleep,
        "SLEEP_IN_BED" to MetricKind.sleep,
        "BLOOD_GLUCOSE" to MetricKind.glucose,
        "BLOOD_GLUCOSE_FASTING" to MetricKind.glucose,
        "BLOOD_GLUCOSE_POSTPRANDIAL" to MetricKind.glucose,
        "BLOOD_GLUCOSE_RANDOM" to MetricKind.glucose,
        "BLOOD_GLUCOSE_BEDTIME" to MetricKind.glucose,
        "FLIGHTS_CLIMBED" to MetricKind.flightsClimbed,
        "TIME_IN_DAYLIGHT" to MetricKind.timeInDaylight,
        "ACTIVE_ENERGY_BURNED" to MetricKind.activeEnergy,
        "WALKING_RUNNING_DISTANCE" to MetricKind.distanceWalkingRunning,
    )
}

// omitted: PersonalRecordKindTint, color: one colour for every kind; the card names it when its screen comes
