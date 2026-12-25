package dev.healthlog.android.screens.insights.sub

import dev.healthlog.android.util.localized

/** The name of a class the server gives a target. A name it does not know stays as it came. */
object InsightsTargetStatusLabel {
    fun label(`for`: String): String = when (`for`) {
        "Underweight" -> localized("targets.status.underweight")
        "Normal" -> localized("targets.status.normal")
        "Overweight" -> localized("targets.status.overweight")
        "Obesity Grade I" -> localized("targets.status.obesityGrade1")
        "Obesity Grade II" -> localized("targets.status.obesityGrade2")
        "Obesity Grade III" -> localized("targets.status.obesityGrade3")
        "Optimal" -> localized("targets.status.optimal")
        "High-normal" -> localized("targets.status.highNormal")
        "Hypertension Grade 1" -> localized("targets.status.hypertensionGrade1")
        "Hypertension Grade 2" -> localized("targets.status.hypertensionGrade2")
        "Hypertension Grade 3" -> localized("targets.status.hypertensionGrade3")
        "Below typical range" -> localized("targets.status.belowTypicalRange")
        "Elevated" -> localized("targets.status.elevated")
        "Above typical range" -> localized("targets.status.aboveTypicalRange")
        "Significantly low" -> localized("targets.status.significantlyLow")
        "Slightly low" -> localized("targets.status.slightlyLow")
        "On target" -> localized("targets.status.onTarget")
        "Slightly elevated" -> localized("targets.status.slightlyElevated")
        "Significantly elevated" -> localized("targets.status.significantlyElevated")
        "Far too short" -> localized("targets.status.farTooShort")
        "Too short" -> localized("targets.status.tooShort")
        "Slightly long" -> localized("targets.status.slightlyLong")
        "Far too long" -> localized("targets.status.farTooLong")
        "Below essential" -> localized("targets.status.belowEssential")
        "Essential" -> localized("targets.status.essential")
        "Athletic" -> localized("targets.status.athletic")
        "Fitness" -> localized("targets.status.fitness")
        "Acceptable" -> localized("targets.status.acceptable")
        "Obese" -> localized("targets.status.obese")
        "Very low" -> localized("targets.status.veryLow")
        "Low active" -> localized("targets.status.lowActive")
        "Moderately active" -> localized("targets.status.moderatelyActive")
        "Active" -> localized("targets.status.active")
        "Very active" -> localized("targets.status.veryActive")
        "Good" -> localized("targets.status.good")
        "Moderate" -> localized("targets.status.moderate")
        "Low" -> localized("targets.status.low")
        "High" -> localized("targets.status.high")
        "Very good" -> localized("targets.status.veryGood")
        "Very stable" -> localized("targets.status.veryStable")
        "Stable" -> localized("targets.status.stable")
        "Fluctuating" -> localized("targets.status.fluctuating")
        else -> `for`
    }
}
// inlined: keys: label
