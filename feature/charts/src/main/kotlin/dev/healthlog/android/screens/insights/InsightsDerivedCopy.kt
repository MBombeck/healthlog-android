package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.util.localized
import kotlin.math.abs

/** The names and the words of the scores the server works out. */
object InsightsDerivedCopy {
    fun title(`for`: String): String = when (`for`) {
        "READINESS" -> localized("Readiness")
        "SLEEP_SCORE" -> localized("Sleep score")
        "RECOVERY_SCORE" -> localized("Recovery")
        "STRESS_SCORE" -> localized("Stress")
        "STRAIN_SCORE" -> localized("Daily load")
        "FITNESS_AGE" -> localized("Cardio fitness")
        "VASCULAR_AGE_DELTA" -> localized("Vascular age")
        "HRV_BALANCE" -> localized("HRV balance")
        else -> `for`
    }

    /** Whole years, cut and not rounded, as on iOS. */
    private fun magnitude(years: Double): Int = abs(years).toInt()

    fun fitnessHeadline(years: Double?): String = when {
        years == null || years == 0.0 -> localized("Cardio fitness typical for your age")
        years < 0 -> localized("Cardio fitness of someone ~%lld yr younger", magnitude(years))
        else -> localized("Cardio fitness ~%lld yr above your age", magnitude(years))
    }

    fun vascularHeadline(years: Double?): String = when {
        years == null || years == 0.0 -> localized("In line with your age")
        years < 0 -> localized("%lld yr below your age", magnitude(years))
        else -> localized("%lld yr above your age", magnitude(years))
    }

    fun hrvHeadline(band: String?): String? = when (band) {
        "balanced" -> localized("Balanced for you")
        "unbalanced" -> localized("Above your usual range")
        "low" -> localized("Below your usual range")
        else -> null
    }

    /** The recovery of a device is told as the device's. */
    fun caveat(`for`: DerivedMetricDTO, source: ScoreSource): String? = when {
        `for`.metric != "RECOVERY_SCORE" || source.origin != ScoreOrigin.device -> caveat(`for`.metric)
        source.device == MeasurementSource.whoop -> localized("From your WHOOP recovery — descriptive, not a clinical recovery measure.")
        else -> WellnessScorePresentation.deviceRecoveryName(source)?.let { localized("insights.recovery.device.caveat %@", it) } ?: caveat(`for`.metric)
    }

    fun caveat(`for`: String): String? = when (`for`) {
        "READINESS" -> localized("A wellness proxy, not a recovery or clinical score.")
        "RECOVERY_SCORE" -> localized("A descriptive wellness proxy, not a training-grade or clinical recovery measure.")
        "STRAIN_SCORE" -> localized("A descriptive activity-load proxy, not a clinical or training-grade load measure.")
        "VASCULAR_AGE_DELTA" -> localized("Your device's own estimate — HealthLog only re-frames it, it does not compute it.")
        else -> null
    }

    fun whatIs(`for`: DerivedMetricDTO, source: ScoreSource): String? = when {
        `for`.metric != "RECOVERY_SCORE" || source.origin != ScoreOrigin.device -> whatIs(`for`.metric)
        source.device == MeasurementSource.whoop -> localized("How well your body has bounced back, taken straight from your WHOOP recovery.")
        else -> WellnessScorePresentation.deviceRecoveryName(source)?.let { localized("insights.recovery.device.whatIs %@", it) } ?: whatIs(`for`.metric)
    }

    fun whatIs(`for`: String): String? = when (`for`) {
        "READINESS" -> localized("How ready your body looks for the day, blended from your resting heart rate, HRV and sleep.")
        "SLEEP_SCORE" -> localized("A single 0–100 read on last night's sleep — its length, depth and how settled it was.")
        "RECOVERY_SCORE" -> localized("How well your body has bounced back, read mainly from your heart-rate variability versus your own baseline.")
        "STRESS_SCORE" -> localized("An HRV-derived read of physiological load — how taxed your nervous system looks compared with your calm baseline.")
        "STRAIN_SCORE" -> localized("How much physical load you put on your body today, from your activity and elevated heart rate.")
        "FITNESS_AGE" -> localized("What your cardio fitness (VO₂max) suggests your body's age is, compared with your real age.")
        "VASCULAR_AGE_DELTA" -> localized("What your blood-pressure pattern suggests your arteries' age is, compared with your real age.")
        "HRV_BALANCE" -> localized("Whether your heart-rate variability is sitting in, above or below your own usual range.")
        else -> null
    }

    fun whatIsTitle(`for`: String): String = localized("What is %@?", title(`for`))

    /** The window a score rests on, with the grain of the values behind it where the app knows the word. */
    fun provenanceLine(`for`: DerivedMetricDTO.Provenance): String =
        sourceLabel(`for`.source)?.let { localized("insights.provenance %@ %lld", it, `for`.windowDays) } ?: localized("insights.provenance.window %lld", `for`.windowDays)

    fun sourceLabel(source: String): String? = when (source) {
        "DAY" -> localized("insights.provenance.source.day")
        "WEEK" -> localized("insights.provenance.source.week")
        "MONTH" -> localized("insights.provenance.source.month")
        "YEAR" -> localized("insights.provenance.source.year")
        "live" -> localized("insights.provenance.source.live")
        else -> null
    }
}
