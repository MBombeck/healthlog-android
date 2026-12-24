package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.HealthScoreBreadthReason
import dev.healthlog.android.models.HealthScorePillar
import dev.healthlog.android.util.localized

/** The words of the health score. What its settings need; the start page brings the rest. */
object HealthScorePresentation {
    fun labelKey(`for`: HealthScorePillar): String = when (`for`) {
        HealthScorePillar.BloodPressure -> "Blood pressure"
        HealthScorePillar.Glycaemia -> "Blood sugar"
        HealthScorePillar.Activity -> "Activity"
        HealthScorePillar.Sleep -> "Sleep"
        HealthScorePillar.Adiposity -> "Waist"
        HealthScorePillar.Wellbeing -> "Wellbeing"
        HealthScorePillar.Fitness -> "Fitness"
        HealthScorePillar.Lipids -> "Blood lipids"
        is HealthScorePillar.Unknown -> "Additional pillar"
    }

    val chosenCompositionExplanation: String
        get() = localized("A score built from a different selection measures something else, so the two numbers cannot be compared.")

    fun explanation(`for`: HealthScoreBreadthReason): String = when (`for`) {
        HealthScoreBreadthReason.NoPillarsSelected -> localized("healthScore.refused.noPillars")
        HealthScoreBreadthReason.ThreeDomainsRequired -> localized(
            "This selection covers fewer than three different areas of health. A composite built from one or two areas would not be an overall score, only that one area under another name — and several pillars can describe the same area, in which case they count together as one.",
        )
        HealthScoreBreadthReason.MeasuredPhysiologicalDomainRequired -> localized(
            "This selection contains no pillar that is physically measured. Without a measurement taken on your body the number would only summarise what you record about yourself, so keep at least one measured pillar in the selection.",
        )
        is HealthScoreBreadthReason.Unknown -> localized("No score can be built from this selection. Add another pillar and try again.")
    }
}
