package dev.healthlog.android.screens.measure

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.relative
import dev.healthlog.android.models.BloodPressureUnit
import dev.healthlog.android.models.GlucoseContext
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.transform
import dev.healthlog.android.screens.charts.MetricDurationFormat
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.localized
import java.time.Instant
import java.util.Locale
import kotlin.math.abs

// What the form knows of a person's own habits, by the rules of the web's form:
// the kinds they log by hand, their last reading of a kind, whether the typed
// value is far from it, and the context a new glucose reading starts with.

/** When a typed reading is far enough from the last one to ask "is that right?". A question, never a refusal. */
internal object MeasureLastValueDeviation {
    sealed interface Threshold {
        /** The change as a share of the last value. */
        data class Relative(val share: Double) : Threshold

        /** The change in the stored unit. */
        data class Absolute(val limit: Double) : Threshold
    }

    /** A kind that is missing moves by large amounts as a matter of course. */
    val thresholds: Map<MetricKind, Threshold> = mapOf(
        MetricKind.weight to Threshold.Relative(0.1),
        MetricKind.bodyWater to Threshold.Relative(0.15),
        MetricKind.boneMass to Threshold.Relative(0.15),
        MetricKind.fatMass to Threshold.Relative(0.15),
        MetricKind.fatFreeMass to Threshold.Relative(0.15),
        MetricKind.leanBodyMass to Threshold.Relative(0.15),
        MetricKind.muscleMass to Threshold.Relative(0.15),
        MetricKind.bodyFat to Threshold.Absolute(8.0),
        MetricKind.pulse to Threshold.Relative(0.5),
        MetricKind.restingHeartRate to Threshold.Relative(0.3),
        MetricKind.spo2 to Threshold.Absolute(6.0),
        MetricKind.bodyTemperature to Threshold.Absolute(1.5),
        MetricKind.waistCircumference to Threshold.Relative(0.1),
        MetricKind.gripStrength to Threshold.Relative(0.3),
    )

    /** For each half on its own. */
    val bloodPressure: Threshold = Threshold.Relative(0.3)

    fun deviates(value: Double, from: Double?, threshold: Threshold?): Boolean {
        if (threshold == null || from == null || !value.isFinite() || !from.isFinite()) return false
        val delta = abs(value - from)
        return when (threshold) {
            is Threshold.Absolute -> delta > threshold.limit
            is Threshold.Relative -> from != 0.0 && delta / abs(from) > threshold.share
        }
    }

    fun deviates(kind: MetricKind, canonical: Double?, last: Measurement?): Boolean {
        val lastValue = (last?.value as? MeasurementValue.Scalar)?.value ?: return false
        return canonical != null && deviates(canonical, lastValue, thresholds[kind])
    }

    /** A half that is not typed yet says nothing. */
    fun deviates(systolic: Double?, diastolic: Double?, last: Measurement?): Boolean {
        val value = last?.value as? MeasurementValue.BloodPressure ?: return false
        return systolic != null && deviates(systolic, value.systolic, bloodPressure) || diastolic != null && deviates(diastolic, value.diastolic, bloodPressure)
    }
}

internal object MeasureLastValue {
    /** A night in stages and a day in chunks have no one last reading. */
    val withoutLine: Set<MetricKind> = setOf(MetricKind.sleep, MetricKind.steps)

    /** The newest in [rows], from any source: a scale that syncs is still "my last weight". One that only this phone has is not asked. */
    fun reading(of: MetricKind, `in`: List<Measurement>): Measurement? =
        if (of in withoutLine) null else `in`.firstOrNull { it.kind == of && !it.id.startsWith("local-") }
}

/** The kinds a person logs by hand, from their own readings, so every device of theirs offers the same. */
internal object MeasureRecentEntryKinds {
    const val manualRowWindow = 60
    const val maximum = 3

    /** A pulse taken with a blood pressure is part of that reading; one typed alone stays a pulse. */
    fun kinds(from: List<Measurement>, offered: List<MetricKind>, maximum: Int = this.maximum): List<MetricKind> {
        val manual = from.filter { it.source == MeasurementSource.manual }.take(manualRowWindow)
        val pressures = manual.filter { it.kind == MetricKind.bloodPressure }.mapTo(mutableSetOf()) { it.recordedAt }
        return manual.map { if (it.kind == MetricKind.pulse && it.recordedAt in pressures) MetricKind.bloodPressure else it.kind }
            .filter { it in offered }.distinct().take(maximum)
    }

    /** The one "Save and next" goes on to. */
    fun next(after: MetricKind, recent: List<MetricKind>): MetricKind? = recent.firstOrNull { it != after }
}

/** The context a new glucose reading starts with: that of the last one taken around this time of day, else fasting before ten and after a meal from then on. */
internal object GlucoseContextDefault {
    const val similarMinutes = 90
    const val fastingUntilHour = 10
    const val historyWindow = 20

    /** The time of day is that of the account. */
    fun context(at: Instant, history: List<Measurement>, calendar: Calendar = ProfileDay.calendar(ProfileDay.timeZone)): GlucoseContext =
        history.filter { it.kind == MetricKind.glucose }.take(historyWindow)
            .firstOrNull { it.glucoseContext != null && clockDistance(it.recordedAt, at, calendar) <= similarMinutes }?.glucoseContext
            ?: if (calendar.hour(at) < fastingUntilHour) GlucoseContext.fasting else GlucoseContext.afterMeal

    /** The short way round midnight, in minutes. */
    fun clockDistance(lhs: Instant, rhs: Instant, calendar: Calendar): Int {
        fun minutes(date: Instant) = calendar.hour(date) * 60 + calendar.minute(date)
        val difference = abs(minutes(lhs) - minutes(rhs))
        return minOf(difference, 24 * 60 - difference)
    }
}

/** What a field opens with: the number its row shows, without the sign between the thousands. */
internal object MeasureEditPrefill {
    fun text(canonical: Double, kind: MetricKind, units: UnitPreferences, locale: Locale = Locale.getDefault()): String {
        val transform = units.transform(kind)
        val digits = transform.fractionDigits?.let { it..it } ?: 0..2
        return HLValueFormat.number(transform.display(canonical), fractionDigits = digits, grouping = false, locale = locale)
    }

    /** mmHg whole, kilopascals with one place. */
    fun bloodPressureText(canonical: Double, units: UnitPreferences, locale: Locale = Locale.getDefault()): String {
        val digits = if (units.bloodPressure == BloodPressureUnit.mmHg) 0..0 else 1..1
        return HLValueFormat.number(units.convertBloodPressure(canonical), fractionDigits = digits, grouping = false, locale = locale)
    }
}

internal object MeasureEntryWording {
    /** "72,4 kg", "120/80 mmHg" */
    fun valueText(value: MeasurementValue, kind: MetricKind, units: UnitPreferences): String {
        val number = when (value) {
            is MeasurementValue.Scalar -> MetricDurationFormat.text(value.value, kind = kind) ?: MetricValueFormatter.formatScalar(value.value, kind, units)
            is MeasurementValue.BloodPressure -> MetricValueFormatter.formatBloodPressure(value.systolic, value.diastolic, units)
        }
        val suffix = MetricDurationFormat.unit(MetricValueFormatter.unitSuffix(kind, units), kind = kind)
        return if (suffix.isEmpty()) number else "$number $suffix"
    }

    /** "Gewicht 72,4 kg gespeichert" */
    fun receipt(kind: MetricKind, value: MeasurementValue, units: UnitPreferences): String =
        localized("measure.receipt.saved %@ %@", kind.displayName, valueText(value, kind, units))

    /** "Zuletzt 72,4 kg, gestern" */
    fun lastValue(reading: Measurement, units: UnitPreferences, now: Instant = HLClock.now()): String = localized(
        "measure.lastValue %@ %@", valueText(reading.value, reading.kind, units),
        HLDateFormat.relative(reading.recordedAt, now = now, calendar = ProfileDay.calendar(ProfileDay.timeZone)),
    )
}
