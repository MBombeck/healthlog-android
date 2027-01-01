package dev.healthlog.android.screens.timeline

import androidx.compose.ui.graphics.Color
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.monthYear
import dev.healthlog.android.designsystem.year
import dev.healthlog.android.models.LifeEventCategory
import dev.healthlog.android.models.LifeEventPrecision
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricKindDescriptor
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.ServerName
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineItem
import dev.healthlog.android.models.TimelineItemKind
import dev.healthlog.android.models.TimelineLaneKey
import dev.healthlog.android.models.TimelineRead
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.availabilitySummaryKey
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.models.styled
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.swiftInt
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/**
 * Names and numbers of the rows. A line is named and written the way the rest of
 * the app writes its metric, blood pressure as two lines of its own, a marker by
 * its own name and a symptom by the name the person gave it.
 */
data class TimelineWording(val read: TimelineRead?, val units: UnitPreferences) {
    // MARK: - Names

    /** A type this build cannot name reads as words: its line is a choice of the person's. */
    fun title(forValue: String): String = when {
        forValue == "BLOOD_PRESSURE_SYS" -> localized("timeline.values.bloodPressureSys")
        forValue == "BLOOD_PRESSURE_DIA" -> localized("timeline.values.bloodPressureDia")
        forValue == "MOOD" -> localized("timeline.values.mood")
        forValue.startsWith("lab:") ->
            read?.labSeries?.firstOrNull { it.key == forValue }?.name ?: read?.availableLabs?.firstOrNull { it.key == forValue }?.name
                ?: localized("timeline.values.labUnnamed")
        forValue.startsWith("symptom:") ->
            read?.symptomSeries?.firstOrNull { it.key == forValue }?.label ?: read?.availableSymptoms?.firstOrNull { it.key == forValue }?.label
                ?: localized("timeline.symptoms.unnamed")
        else -> kind(forServerName = forValue)?.descriptor?.title ?: ServerName.kind(forValue)?.displayName ?: ServerName.readable(forValue)
    }

    fun title(forLane: TimelineLaneKey): String = localized(
        when (forLane) {
            TimelineLaneKey.life -> "timeline.lanes.life"
            TimelineLaneKey.illness -> "timeline.lanes.illness"
            TimelineLaneKey.seizures -> "timeline.lanes.seizures"
            TimelineLaneKey.allergies -> "timeline.lanes.allergies"
            TimelineLaneKey.medications -> "timeline.lanes.medications"
            TimelineLaneKey.vaccinations -> "timeline.lanes.vaccinations"
            TimelineLaneKey.visits -> "timeline.lanes.visits"
            TimelineLaneKey.labs -> "timeline.lanes.labs"
            TimelineLaneKey.documents -> "timeline.lanes.documents"
            TimelineLaneKey.cycle -> "timeline.lanes.cycle"
        },
    )

    /** How an item reads on its bar or in the summary: codes in words, never raw. */
    fun words(item: TimelineItem): String = when (item.kind) {
        TimelineItemKind.lifeEvent ->
            // A title the server could not read leaves the kind of the event.
            item.label.ifEmpty { LifeEventCategory.entries.fromRawValue(item.sub)?.label ?: localized("timeline.lanes.life") }
        TimelineItemKind.travel -> localized("timeline.item.travel")
        TimelineItemKind.cycle -> localized("timeline.item.cycle")
        TimelineItemKind.pregnancy -> localized("timeline.item.pregnancy")
        TimelineItemKind.postpartum -> localized("timeline.item.postpartum")
        TimelineItemKind.seizureDay -> seizureDayWords(label = item.label, sub = item.sub)
        TimelineItemKind.labDay -> item.sub?.swiftInt()?.let { localized("timeline.item.labDay %lld", it) } ?: localized("timeline.lanes.labs")
        TimelineItemKind.medication, TimelineItemKind.doseChange, TimelineItemKind.course ->
            listOfNotNull(item.label, item.shownDose).filter { it.isNotEmpty() }.joinToString(" ")
        TimelineItemKind.episode, TimelineItemKind.chronic, TimelineItemKind.allergy, TimelineItemKind.pause, TimelineItemKind.vaccination,
        TimelineItemKind.visit, TimelineItemKind.procedure, TimelineItemKind.document, TimelineItemKind.other,
        -> item.label
    }

    // MARK: - Numbers

    /** In the unit the app shows it in, with its unit. */
    fun value(value: Double, key: String): String {
        val sentUnit = read?.series?.firstOrNull { it.key == key }?.unit
        val kind = kind(forServerName = key)
        return when {
            key.startsWith("lab:") -> LabUnit.appending(
                read?.labSeries?.firstOrNull { it.key == key }?.unit.orEmpty(),
                // More than two places when a small value needs them for three significant digits.
                to = RecordedNumber.statisticText(value, fractionDigits = 2),
            )
            key.startsWith("symptom:") -> localized("timeline.symptoms.value %@", HLNumberFormat.decimalMaximumFractionDigits(value, 1))
            key == "MOOD" -> HLNumberFormat.decimalMaximumFractionDigits(value, 1)
            kind == null -> withUnit(HLNumberFormat.decimalMaximumFractionDigits(value, 1), sentUnit.orEmpty())
            kind.descriptor.formatStyle == MetricKindDescriptor.FormatStyle.durationHM -> {
                val hours = if ((sentUnit?.lowercase() ?: "min").startsWith("h")) value else value / 60
                MetricValueFormatter.styled(hours, MetricKindDescriptor.FormatStyle.durationHM)
            }
            else -> {
                val style = if (kind == MetricKind.bloodPressure) MetricKindDescriptor.FormatStyle.integer else kind.descriptor.formatStyle
                withUnit(
                    MetricValueFormatter.account(value, kind = kind, units = units) { MetricValueFormatter.styled(it, style) },
                    MetricValueFormatter.unitSuffix(kind, units),
                )
            }
        }
    }

    private fun withUnit(number: String, unit: String): String = if (unit.isEmpty()) number else "$number $unit"

    fun trend(trend: TimelineTrend): String? = when (trend) {
        TimelineTrend.rising -> localized("timeline.trend.rising")
        TimelineTrend.falling -> localized("timeline.trend.falling")
        TimelineTrend.steady -> localized("timeline.trend.steady")
        TimelineTrend.unknown -> null
    }

    companion object {
        /** The name of the server to the kind of the app, the diastolic pressure read as blood pressure. */
        val kindByServerName: Map<String, MetricKind> = buildMap {
            put("BLOOD_PRESSURE_DIA", MetricKind.bloodPressure)
            for (kind in MetricKind.entries) kind.availabilitySummaryKey?.let { putIfAbsent(it, kind) }
        }

        fun kind(forServerName: String): MetricKind? = kindByServerName[forServerName]

        /** Whether a line has a name of its own. One without is not newly offered, but stays where the person shows it. */
        fun names(measurement: String): Boolean =
            measurement == "MOOD" || kind(forServerName = measurement) != null || ServerName.kind(measurement) != null

        fun symbol(forLane: TimelineLaneKey): String = when (forLane) {
            TimelineLaneKey.life -> "star"
            TimelineLaneKey.illness -> "thermometer.medium"
            TimelineLaneKey.seizures -> "bolt.circle"
            TimelineLaneKey.allergies -> "allergens"
            TimelineLaneKey.medications -> "pills"
            TimelineLaneKey.vaccinations -> "syringe"
            TimelineLaneKey.visits -> "stethoscope"
            TimelineLaneKey.labs -> "testtube.2"
            TimelineLaneKey.documents -> "doc.text"
            TimelineLaneKey.cycle -> "circle.dotted"
        }

        /** The types of a day by the person's own names, and the count the server sent: a run of several counts as several. */
        fun seizureDayWords(label: String, sub: String?): String {
            val names = label.trimmingWhitespacesAndNewlines()
            val count = sub?.swiftInt() ?: return names.ifEmpty { localized("timeline.lanes.seizures") }
            return if (names.isEmpty()) localized("timeline.item.seizureDay %lld", count) else localized("timeline.item.seizureDay.typed %@ %lld", names, count)
        }
    }
}

/** The sign of an empty lane, from `TimelineGap.swift`. */
val TimelineGap.symbol: String
    get() = when (this) {
        TimelineGap.valuesEmpty -> "waveform.path.ecg"
        TimelineGap.lifeEventsEmpty -> TimelineWording.symbol(TimelineLaneKey.life)
        TimelineGap.illnessEmpty -> TimelineWording.symbol(TimelineLaneKey.illness)
        TimelineGap.seizuresEmpty -> TimelineWording.symbol(TimelineLaneKey.seizures)
        TimelineGap.vaccinationsEmpty -> TimelineWording.symbol(TimelineLaneKey.vaccinations)
        TimelineGap.visitsEmpty -> TimelineWording.symbol(TimelineLaneKey.visits)
        TimelineGap.labsEmpty -> TimelineWording.symbol(TimelineLaneKey.labs)
    }

/**
 * The colours of the timeline: the app's own calm category tones, one for each
 * kind of value. Illness and the person's symptoms are events and stand in ink,
 * so red never means both a blood pressure and an illness. Every row also
 * carries its name, so the colour is never the only sign.
 */
object TimelinePalette {
    fun color(forLane: TimelineLaneKey): Color = when (forLane) {
        TimelineLaneKey.illness, TimelineLaneKey.seizures -> HLColor.inkGraphite
        TimelineLaneKey.medications -> HLColor.wellnessCardioHue
        TimelineLaneKey.allergies -> HLColor.wellnessRecoveryHue
        TimelineLaneKey.vaccinations -> HLColor.wellnessTagesformHue
        TimelineLaneKey.visits, TimelineLaneKey.labs -> HLColor.wellnessHrvBalanceHue
        TimelineLaneKey.cycle -> HLColor.wellnessVascularHue
        TimelineLaneKey.life, TimelineLaneKey.documents -> HLText.secondary
    }

    fun color(forValue: String): Color = when {
        forValue.startsWith("lab:") -> HLColor.wellnessBelastungHue
        forValue.startsWith("symptom:") -> HLColor.inkGraphite
        forValue == "MOOD" -> HLColor.wellnessCardioHue
        else -> TimelineWording.kind(forServerName = forValue)?.let(::color) ?: HLChartTints.series
    }

    private fun color(kind: MetricKind): Color = when (kind) {
        MetricKind.bloodPressure -> HLColor.wellnessStressHue
        MetricKind.pulse, MetricKind.restingHeartRate, MetricKind.hrv, MetricKind.hrvRMSSD, MetricKind.walkingHeartRate, MetricKind.averageHeartRate,
        MetricKind.maxHeartRate, MetricKind.cardioRecovery, MetricKind.vo2Max,
        -> HLColor.wellnessRecoveryHue
        MetricKind.weight, MetricKind.bmi, MetricKind.bodyFat, MetricKind.fatMass, MetricKind.leanBodyMass, MetricKind.muscleMass,
        MetricKind.waistCircumference, MetricKind.bodyWater,
        -> HLColor.wellnessVascularHue
        MetricKind.sleep, MetricKind.sleepScore, MetricKind.sleepPerformance, MetricKind.sleepEfficiency, MetricKind.sleepNeed, MetricKind.sleepDebt,
        MetricKind.sleepConsistency, MetricKind.papUsage, MetricKind.papAhi, MetricKind.papLeak, MetricKind.papPressure,
        -> HLColor.wellnessHrvBalanceHue
        MetricKind.steps, MetricKind.activeEnergy, MetricKind.dayStrain, MetricKind.strainScore, MetricKind.flightsClimbed, MetricKind.distanceWalkingRunning,
        MetricKind.glucose,
        -> HLColor.wellnessTagesformHue
        MetricKind.spo2, MetricKind.respiratoryRate, MetricKind.bodyTemperature, MetricKind.wristTemperature, MetricKind.skinTemperature,
        -> HLColor.wellnessCardioHue
        else -> HLChartTints.series
    }
}

/** The date in words, no more exact than the person said: "14 September 2023", "September 2023", "2023". */
fun LifeEventPrecision.text(key: String): String {
    val day = TimelineDay.number(key) ?: return key
    return when (this) {
        LifeEventPrecision.day -> TimelineAccessibility.day(day)
        LifeEventPrecision.month -> HLDateFormat.monthYear(TimelineDay.date(day))
        LifeEventPrecision.year -> HLDateFormat.year(TimelineDay.date(day))
    }
}
// inlined: SeizureSymbols.module: "bolt.circle", the diary is a module of its own
// inlined: ServerName.measurement: the name of `ServerName.kind`
