package dev.healthlog.android.screens.insights

import androidx.compose.foundation.layout.size
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLScoreRingTone
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.ServerMeasurementSource
import dev.healthlog.android.models.ServerName
import dev.healthlog.android.models.hasValue
import dev.healthlog.android.models.serverCases
import dev.healthlog.android.models.toDomain
import dev.healthlog.android.repositories.TimelineRepository
import dev.healthlog.android.screens.insights.sub.DeviceRecoveryPresentation
import dev.healthlog.android.screens.insights.sub.SleepScoreGap
import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded

/** Whose number a score is. It labels the tile and the page, it never changes the ring. */
enum class ScoreOrigin {
    /** HealthLog's own score from several values, the `computed` of the server. */
    healthLog,

    /** Worked out by HealthLog from the heart data, reported by no device. */
    estimate,

    /** The device's own number. */
    device,
    ;

    val label: String?
        get() = when (this) {
            healthLog -> null
            estimate -> localized("insights.scores.origin.estimate")
            device -> localized("insights.scores.origin.device")
        }
}

/** Whose number a score is and, for the number of a device, which. */
data class ScoreSource(val origin: ScoreOrigin, val device: MeasurementSource? = null)

/** How a score of the server is told: its ring, its parts, whose it is. */
object WellnessScorePresentation {
    /** The scores that carry an assessment of their own. */
    fun isAssessable(metric: String): Boolean = metric in setOf("READINESS", "SLEEP_SCORE", "RECOVERY_SCORE", "STRAIN_SCORE", "STRESS_SCORE")

    fun isInsufficient(dto: DerivedMetricDTO): Boolean = !dto.isOK || dto.value == null

    /** A recovery of WHOOP on a server before `insights.score-origin`. */
    fun isWhoopNativeRecovery(dto: DerivedMetricDTO): Boolean = dto.metric == "RECOVERY_SCORE" && dto.provenance.inputs.any { "WHOOP" in it.uppercase() }

    /** 0 to 1; null without a score of today. */
    fun ringFraction(dto: DerivedMetricDTO): Double? = if (isStale(dto)) null else dto.value?.score?.let { (it / 100).coerceIn(0.0, 1.0) }

    /** The short word for the balance of the heart rate variability. */
    fun hrvBalanceValueText(dto: DerivedMetricDTO): String? = when (dto.value?.band) {
        "balanced" -> localized("hrvBalance.short.balanced")
        "unbalanced" -> localized("hrvBalance.short.high")
        "low" -> localized("hrvBalance.short.low")
        else -> null
    }

    /** The band of the server and nothing else. */
    fun ringTone(dto: DerivedMetricDTO): HLScoreRingTone = HLScoreRingTone.resolve(serverBand = dto.value?.band, hasValue = !isInsufficient(dto), isFromToday = !isStale(dto))

    /** Stress and strain: the server bands them the other way round. */
    fun isLoad(dto: DerivedMetricDTO): Boolean = dto.metric == "STRESS_SCORE" || dto.metric == "STRAIN_SCORE"

    /** The score rests on an earlier day. */
    fun isStale(dto: DerivedMetricDTO): Boolean = dto.value?.fresh == false

    private fun staleDay(dto: DerivedMetricDTO, calendar: Calendar, language: AppLanguage): String? =
        if (isStale(dto)) dto.value?.restsOnDay?.let { shortDayText(it, calendar, language) } else null

    /** "Last 81 on 24.11." under the ring of a stale score. */
    fun lastOnText(dto: DerivedMetricDTO, calendar: Calendar = Calendar.current, language: AppLanguage = AppLanguage.current): String? {
        val day = staleDay(dto, calendar, language) ?: return null
        return localized("insights.score.lastOn %@ %@", dto.value?.score?.rounded()?.toInt()?.toString() ?: return null, day)
    }

    /** "Values from 24.11." over the parts of a stale score. */
    fun contributorsHeading(dto: DerivedMetricDTO, calendar: Calendar = Calendar.current, language: AppLanguage = AppLanguage.current): String? =
        staleDay(dto, calendar, language)?.let { localized("insights.score.valuesFrom %@", it) }

    /** The day a score rests on, short ("24.11."). Null for a text that is no day. */
    fun shortDayText(dayKey: String, calendar: Calendar, language: AppLanguage): String? =
        TimelineRepository.date(fromDayKey = dayKey, calendar = calendar)?.let { HLDateFormat.shortDayMonth(it, language = language, calendar = calendar) }

    /** The number of today, or nothing. */
    fun scoreValueText(dto: DerivedMetricDTO): String? = if (isStale(dto)) null else dto.value?.score?.rounded()?.toInt()?.toString()

    /** The parts, those with a value first, the heaviest on top. A part without a name or without a reason for its gap has no row. */
    fun rankedContributors(dto: DerivedMetricDTO): List<Contributor> = dto.value?.contributors.orEmpty().mapNotNull { row ->
        if (Contributor.name(row.key, label = row.label) == null) return@mapNotNull null
        if (row.value != null) return@mapNotNull Contributor(row.key, row.value, row.weight, serverLabel = row.label)
        val reason = SleepScoreGap.entries.firstOrNull { it.rawValue == row.gap }?.reasonLine(nights = dto.value?.rhythmNights, minimum = dto.value?.rhythmMinNights)
        reason?.let { Contributor(row.key, value = null, row.weight, gapReason = it, serverLabel = row.label) }
    }.sortedWith(compareByDescending<Contributor> { it.value != null }.thenByDescending { it.weight })

    /** The share of a score that has no row. */
    fun unnamedShare(dto: DerivedMetricDTO): Double? =
        unnamedShare(dto.value?.contributors.orEmpty().filter { Contributor.name(it.key, label = it.label) != null }.map { it.weight })

    fun unnamedShare(weights: List<Double>): Double? = weights.sum().let { if (it > 0 && it < 0.99) 1 - it else null }

    /** One part of a score, ready for its row. */
    data class Contributor(
        val key: String,
        val value: Double?,
        val weight: Double,
        /** Why a part that is held back has no value. */
        val gapReason: String? = null,
        /** The name the server sent, for a key the app cannot name. */
        val serverLabel: String? = null,
    ) {
        val fraction: Double? get() = value?.let { (it / 100).coerceIn(0.0, 1.0) }
        val label: String get() = name(key, label = serverLabel).orEmpty()
        val valueText: String get() = value?.rounded()?.toInt()?.toString().orEmpty()

        /** The page of the values behind it. */
        val deepNavKind: MetricKind?
            get() = when (key) {
                "rhr" -> MetricKind.restingHeartRate
                "hrv" -> MetricKind.hrv
                "sleep", "sleepDebt" -> MetricKind.sleep
                "respiratory" -> MetricKind.respiratoryRate
                "spo2" -> MetricKind.spo2
                else -> null
            }

        companion object {
            /** The app's name of a part, else the server's, else none. */
            fun name(key: String, label: String?): String? = ServerName.shown(own = ownName(key), label = label)

            private fun ownName(key: String): String? = when (key) {
                "rhr" -> localized("Resting heart rate")
                "hrv" -> localized("Heart rate variability")
                "sleep" -> localized("Sleep")
                "respiratory" -> localized("Respiratory rate")
                "mood" -> localized("Mood")
                "sufficiency" -> localized("Duration")
                "efficiency" -> localized("Efficiency")
                "consistency" -> localized("Consistency")
                "timing" -> localized("Timing")
                "composition" -> localized("Stages")
                // The parts of the night, server 1.51.
                "load" -> localized("workouts.summary.measure.load")
                "sleepDebt" -> localized("Sleep debt")
                "temperature" -> localized("records.metric.bodyTemperature")
                "spo2" -> localized("Blood oxygen")
                "effort" -> localized("measurements.shortTypePhysicalEffort")
                else -> null
            }
        }
    }

    /** How many vital signs stand outside their usual band today, and which. */
    data class DeviationSummary(val fired: Boolean, val contributing: List<String>, val checked: Int, /** An illness explains them. */ val illnessExplained: Boolean = false) {
        val contributingCount: Int get() = contributing.size
    }

    fun deviationSummary(dto: DerivedMetricDTO): DeviationSummary? {
        val value = dto.value?.takeIf { dto.metric == "COINCIDENT_DEVIATION" } ?: return null
        return DeviationSummary(value.fired ?: false, value.contributing.orEmpty().map { it.type }, value.vitals.orEmpty().size, value.illnessExplained ?: false)
    }

    /** The one rule for "Signals of the day": only when there is something to say. */
    fun showsSignalsSection(summary: DeviationSummary?): Boolean = summary != null && summary.fired && summary.contributingCount > 0

    /** The scores that carry an origin. */
    val originScores = setOf("RECOVERY_SCORE", "STRESS_SCORE", "STRAIN_SCORE")

    /** Whose number it is. With [contract] a score without an origin is HealthLog's own; before, it is told from the score. */
    fun source(dto: DerivedMetricDTO, contract: Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.scoreOrigin)): ScoreSource = when {
        dto.metric !in originScores -> ScoreSource(ScoreOrigin.healthLog)
        dto.value?.origin?.raw != null -> when (dto.value?.origin?.raw) {
            "estimate" -> ScoreSource(ScoreOrigin.estimate)
            "device" -> ScoreSource(ScoreOrigin.device, measurementSource(dto.value?.deviceSource?.raw))
            // `computed`, and a word a newer server adds: no label.
            else -> ScoreSource(ScoreOrigin.healthLog)
        }
        contract -> ScoreSource(ScoreOrigin.healthLog)
        else -> originBeforeContract(dto)
    }

    fun origin(dto: DerivedMetricDTO, contract: Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.scoreOrigin)): ScoreOrigin = source(dto, contract).origin

    fun originBeforeContract(dto: DerivedMetricDTO): ScoreSource = when {
        dto.metric == "STRESS_SCORE" -> ScoreSource(ScoreOrigin.estimate)
        dto.metric == "STRAIN_SCORE" -> ScoreSource(if (isDeviceStrain(dto)) ScoreOrigin.device else ScoreOrigin.estimate)
        isWhoopNativeRecovery(dto) -> ScoreSource(ScoreOrigin.device, MeasurementSource.whoop)
        else -> ScoreSource(ScoreOrigin.healthLog)
    }

    fun measurementSource(wire: String?): MeasurementSource? = ServerMeasurementSource.serverCases.firstOrNull { it.rawValue == wire }?.toDomain()

    /** The maker's name for its recovery ("WHOOP Recovery"). */
    fun deviceRecoveryName(source: ScoreSource): String? = if (source.origin == ScoreOrigin.device) source.device?.let { DeviceRecoveryPresentation.label(it) } else null

    /** "Daily load of your device: 12.4 of 21". */
    fun deviceStrainCaption(dto: DerivedMetricDTO): String? {
        val device = dto.value?.device?.takeIf { dto.metric == "STRAIN_SCORE" } ?: return null
        return localized("insights.strain.deviceCaption %@ %lld", HLNumberFormat.decimal(device.value, fractionDigits = 1), device.scaleMax.rounded().toInt())
    }

    /** "Stress (estimate)". */
    fun estimateTitle(metric: String): String = when (metric) {
        "STRESS_SCORE" -> localized("insights.deviceScores.stress")
        "STRAIN_SCORE" -> localized("insights.deviceScores.strain")
        else -> InsightsDerivedCopy.title(metric)
    }

    fun isDeviceStrain(dto: DerivedMetricDTO): Boolean = dto.metric == "STRAIN_SCORE" && dto.value?.device != null
}

// omitted: Archetype, archetype, resolve, scoreWithBreakdown, scoreProvenanceOnly, fitnessGauge, deviationCount, textReframe, fitnessGaugeFraction, hrvBalanceFraction, vascularDeltaFraction: no view of iOS reads them any more, every score is a ring or a value tile
// inlined: nightPartName: ownName
// omitted: id: the rows are told apart by their key
// omitted: vitalLabel: an earlier build named the vital signs here
