package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.HealthScore
import dev.healthlog.android.models.HealthScoreBasis
import dev.healthlog.android.models.HealthScoreBreadthReason
import dev.healthlog.android.models.HealthScoreCompositionNotice
import dev.healthlog.android.models.HealthScoreConfidenceBand
import dev.healthlog.android.models.HealthScoreDeltaReason
import dev.healthlog.android.models.HealthScorePillar
import dev.healthlog.android.models.HealthScorePillarReport
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized
import java.time.Instant
import java.util.Locale

/**
 * The words of the health score. When the server held a comparison back because
 * its own way of measuring changed, the text says that the method moved, never
 * that the person did.
 */
object HealthScorePresentation {
    /** The explaining cards of the page, in their order. Each one is earned by a field the server sent. */
    enum class Section {
        /** Why there is no comparison with last week. */
        deltaReason,

        /** Which parts carried the score, and which one set the colour. */
        composition,
        confidence,

        /** A rest phase frames the window. */
        restMode,
    }

    fun sections(`for`: HealthScore): List<Section> = listOfNotNull(
        Section.deltaReason.takeIf { `for`.deltaReason != null },
        Section.composition.takeIf { !`for`.composition.isNullOrEmpty() },
        Section.confidence.takeIf { `for`.confidence != null },
        Section.restMode.takeIf { `for`.activeRestMode != null },
    )

    /** The one place a part of the score is named. */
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

    fun label(`for`: HealthScorePillar): String = localized(labelKey(`for`))

    /** "Based on N of M areas": what tells a score of one area from a full one. */
    fun basisLine(basis: HealthScoreBasis): String = localized("healthScore.basis %lld %lld", basis.domains, basis.recommended)

    /** No reading taken on the body counted. */
    val basisWithoutPhysiology: String
        get() = localized("healthScore.basis.noPhysiological")

    /** The parts that came and went, as long as the server reports the notice as open. */
    fun noticeLines(notice: HealthScoreCompositionNotice): List<String> {
        if (!notice.isShowable) return emptyList()
        fun names(pillars: List<HealthScorePillar>) = LocaleFormats.current.list(pillars.map(::label), Locale.getDefault())
        return listOfNotNull(
            if (notice.joined.isEmpty()) null else localized("healthScore.notice.joined %@", names(notice.joined)),
            if (notice.left.isEmpty()) null else localized("healthScore.notice.left %@", names(notice.left)),
        )
    }

    /** Read aloud after the score, a whole sentence: it stands in one run with the number. */
    val chosenCompositionA11y: String
        get() = localized("The pillars behind this score were chosen by you.")

    /** About the selections and not about the reader: it stands beside a score of one's own choice and beside a save that is about to change it. */
    val chosenCompositionExplanation: String
        get() = localized("A score built from a different selection measures something else, so the two numbers cannot be compared.")

    /** Why the server will not build a score from this selection. Each sentence says what the limit is for. */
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

    fun label(`for`: HealthScoreConfidenceBand): String = when (`for`) {
        HealthScoreConfidenceBand.High -> localized("High confidence")
        HealthScoreConfidenceBand.Medium -> localized("Medium confidence")
        HealthScoreConfidenceBand.Low -> localized("Low confidence")
        HealthScoreConfidenceBand.Draft -> localized("Provisional")
        is HealthScoreConfidenceBand.Unknown -> localized("Confidence unknown")
    }

    /** In place of the change since last week. */
    fun shortLabel(`for`: HealthScoreDeltaReason): String = when (`for`) {
        HealthScoreDeltaReason.AlgorithmChanged -> localized("Calculation changed")
        HealthScoreDeltaReason.ConfigChanged -> localized("Selection changed")
        HealthScoreDeltaReason.CompositionChanged -> localized("Different basis")
        HealthScoreDeltaReason.FirstEligibilityWindow -> localized("First full week")
        HealthScoreDeltaReason.BelowNoiseFloor -> localized("Within normal variation")
        HealthScoreDeltaReason.NoPreviousWindow -> localized("No previous week")
        HealthScoreDeltaReason.NoCurrentScore -> localized("No current value")
        is HealthScoreDeltaReason.Unknown -> localized("No comparison")
    }

    fun explanation(`for`: HealthScoreDeltaReason): String = when (`for`) {
        HealthScoreDeltaReason.AlgorithmChanged -> localized(
            "The way this score is calculated changed. Any step you see is a change in the method, not a change in you — so this week is not compared with the last one.",
        )
        HealthScoreDeltaReason.ConfigChanged -> localized("No comparison because you changed what counts toward your score.")
        HealthScoreDeltaReason.CompositionChanged -> localized(
            "Other pillars carried the score than last week, so the two numbers are not measuring the same thing. No comparison is shown.",
        )
        HealthScoreDeltaReason.FirstEligibilityWindow -> localized(
            "This is the first week with enough data for a score. There is nothing before it to compare against yet.",
        )
        HealthScoreDeltaReason.BelowNoiseFloor -> localized(
            "The change stayed smaller than this score's own margin of variation, so it is not reported as a change.",
        )
        HealthScoreDeltaReason.NoPreviousWindow -> localized("There is no previous week to compare against.")
        HealthScoreDeltaReason.NoCurrentScore -> localized("There is no current value to compare.")
        is HealthScoreDeltaReason.Unknown -> localized("No week-over-week comparison is available for this score.")
    }

    /** Explains the colour, never judges the part. */
    fun bandSetterLine(`for`: HealthScorePillar): String = localized("%@ set the colour of this score.", label(`for`))

    /** [dayMonth] writes a day, `HLDateFormat::dayMonth`: the dates are a module above this one. */
    fun restModeLine(since: Instant?, dayMonth: (Instant) -> String): String =
        if (since == null) localized("A rest phase is running. It frames this score, it does not change it.")
        else localized("A rest phase has been running since %@. It frames this score, it does not change it.", dayMonth(since))
}

/** The server's name where it sent one, else the app's own. */
val HealthScorePillarReport.Pillar.displayName: String
    get() = label ?: HealthScorePresentation.label(id)

/** "Sleep: not recorded" for each part that did not count for a reason no page asks for, where the server worded it. */
val HealthScorePillarReport.reasonLines: List<String>
    get() = pillars.mapNotNull { pillar ->
        val reason = pillar.reason
        val text = pillar.reasonText
        if (pillar.score != null || reason == null || reason in HealthScorePillarReport.branchedReasons || text == null) null else "${pillar.displayName}: $text"
    }
