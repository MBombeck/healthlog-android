package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.util.localized

/** "What is it?", from the catalogue. */
object InsightsExplainer {
    data class Copy(val title: String, val body: String)

    fun slug(`for`: MetricKind): String? = slugTable[`for`]

    /** The name of the metric in the keys of the web. A kind that is missing has no explainer; none is ever made up. */
    private val slugTable: Map<MetricKind, String> = mapOf(
        MetricKind.weight to "weight",
        MetricKind.bloodPressure to "bloodPressure",
        MetricKind.pulse to "pulse",
        MetricKind.glucose to "bloodGlucose",
        MetricKind.bmi to "bmi",
        MetricKind.sleep to "sleep",
        MetricKind.restingHeartRate to "restingHr",
        MetricKind.hrv to "hrv",
        MetricKind.hrvRMSSD to "hrvRmssd",
        MetricKind.spo2 to "oxygenSaturation",
        MetricKind.vo2Max to "cardioFitness",
        MetricKind.respiratoryRate to "respiratoryRate",
        MetricKind.bodyTemperature to "bodyTemperature",
        MetricKind.skinTemperature to "skinTemperature",
        MetricKind.wristTemperature to "wristTemperature",
        MetricKind.bodyWater to "bodyWater",
        MetricKind.boneMass to "boneMass",
        MetricKind.activeEnergy to "activeEnergy",
        MetricKind.flightsClimbed to "flightsClimbed",
        MetricKind.timeInDaylight to "daylight",
        MetricKind.fatFreeMass to "fatFreeMass",
        MetricKind.fatMass to "fatMass",
        MetricKind.leanBodyMass to "leanBodyMass",
        MetricKind.muscleMass to "muscleMass",
        MetricKind.visceralFat to "visceralFat",
        MetricKind.pulseWaveVelocity to "pulseWaveVelocity",
        MetricKind.vascularAge to "vascularAge",
        MetricKind.walkingHeartRate to "walkingHeartRate",
        MetricKind.walkingSpeed to "walkingSpeed",
        MetricKind.walkingAsymmetry to "walkingAsymmetry",
        MetricKind.walkingSteadiness to "walkingSteadiness",
        MetricKind.walkingStepLength to "stepLength",
        MetricKind.walkingDoubleSupport to "doubleSupportTime",
        MetricKind.distanceWalkingRunning to "walkingDistance",
        MetricKind.stairAscentSpeed to "stairAscentSpeed",
        MetricKind.stairDescentSpeed to "stairDescentSpeed",
        MetricKind.sixMinuteWalk to "sixMinuteWalk",
        MetricKind.falls to "falls",
        MetricKind.breathingDisturbances to "breathingDisturbances",
        MetricKind.cardioRecovery to "cardioRecovery",
        MetricKind.audioExposureHeadphone to "headphoneAudio",
        MetricKind.audioExposureEnvironment to "environmentalAudio",
    )

    fun resolve(`for`: MetricKind): Copy? = slug(`for`)?.let { copy(it) }

    fun copy(slug: String): Copy? {
        val title = resolved("insights.subPage.explainer.${slug}Title") ?: return null
        val body = resolved("insights.subPage.explainer.${slug}Body") ?: return null
        return Copy(title, body)
    }

    /** A key without a text comes back as itself. */
    private fun resolved(key: String): String? = localized(key).takeIf { it != key && it.isNotEmpty() }

    // omitted: triggerLabel: no view of iOS 1.7.0 calls it
}
