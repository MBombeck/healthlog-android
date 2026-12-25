package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.size
import dev.healthlog.android.designsystem.HLScoreRingLockup
import dev.healthlog.android.designsystem.HLScoreRingTone
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.models.HealthScore
import dev.healthlog.android.models.HealthScorePillarReport
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.hasValue
import dev.healthlog.android.models.of
import dev.healthlog.android.repositories.series
import dev.healthlog.android.screens.dashboard.HealthScorePresentation
import dev.healthlog.android.screens.dashboard.reasonLines
import dev.healthlog.android.screens.insights.InsightsDerivedCopy
import dev.healthlog.android.screens.insights.ScoreOrigin
import dev.healthlog.android.screens.insights.ScoreSource
import dev.healthlog.android.screens.insights.WellnessScorePresentation
import dev.healthlog.android.screens.timeline.text
import dev.healthlog.android.stores.HealthScoreStore
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded

/** What the page of a score shows, the same shape for every score. */
data class ScoreDetailModel(
    /** `SLEEP_SCORE`, `HEALTH_SCORE`. */
    val id: String,
    val title: String,
    val ring: Ring? = null,
    val origin: ScoreOrigin = ScoreOrigin.healthLog,
    /** One paragraph per entry, as the server worded it. */
    val explanation: List<String> = emptyList(),
    val contributorsHeading: String,
    val rows: List<Row> = emptyList(),
    /** What stands in the place of the rows when the source has none. */
    val breakdownNote: List<String> = emptyList(),
    /** The lines under the rows. */
    val footnotes: List<String> = emptyList(),
    val course: ScoreCourse? = null,
    val whatIsTitle: String,
    val whatIs: String? = null,
    val caveat: String? = null,
) {
    /** Where the row of a part leads. */
    sealed interface Target {
        data class Metric(val kind: MetricKind) : Target
        data object Mood : Target
    }

    /** One value that counts toward the score. */
    data class Row(
        val id: String,
        val label: String,
        /** The weight, or why the value is held back. */
        val detail: String? = null,
        val valueText: String? = null,
        /** 0 to 1; null draws the empty ring. */
        val fraction: Double? = null,
        val tone: HLScoreRingTone = HLScoreRingTone.Neutral,
        val target: Target? = null,
    ) {
        val spokenLabel: String
            get() {
                val statement = listOfNotNull(label, valueText).joinToString(", ")
                if (fraction == null || tone.band == null) return listOfNotNull(statement, detail).joinToString(", ")
                return HLScoreRingLockup.spokenLabel(statement, tone = tone, isLoad = false, detail = detail)
            }
    }

    /** The ring at the head of the page is the ring of its tile. */
    data class Ring(val fraction: Double, val value: String?, val tone: HLScoreRingTone, val isLoad: Boolean, val statement: String, val spokenDetail: String?) {
        companion object {
            fun of(tile: InsightsScoreTileModel): Ring? =
                (tile.dial as? InsightsScoreTileModel.Dial.Score)?.let { Ring(it.fraction, it.value, it.tone, it.isLoad, tile.statement, tile.spokenDetail) }
        }
    }

    enum class Section { explanation, contributors, breakdownNote, course, whatIs }

    /** The parts of the page that have something to show, in the one order of every page. */
    val sections: List<Section>
        get() = listOfNotNull(
            // Whose number it is stands beside the ring; without a ring, above the words.
            Section.explanation.takeIf { explanation.isNotEmpty() || (ring == null && origin.label != null) },
            if (rows.isNotEmpty()) Section.contributors else Section.breakdownNote.takeIf { breakdownNote.isNotEmpty() },
            Section.course.takeIf { course != null },
            Section.whatIs,
        )

    companion object {
        val contributorsTitle: String get() = localized("insights.scoreDetail.whatCounts")

        fun derived(
            dto: DerivedMetricDTO,
            assessment: DerivedMetricDTO.Assessment?,
            canOpenMood: Boolean = true,
            contract: Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.scoreOrigin),
        ): ScoreDetailModel {
            val source = WellnessScorePresentation.source(dto, contract)
            val parts = WellnessScorePresentation.rankedContributors(dto).map { row(it, canOpenMood) }
            val rest = WellnessScorePresentation.unnamedShare(dto)?.takeIf { parts.isNotEmpty() }
            return ScoreDetailModel(
                id = dto.metric,
                title = InsightsDerivedCopy.title(dto.metric),
                ring = Ring.of(InsightsScoreTileModel.derived(dto, contract)),
                origin = source.origin,
                // The words of today do not fit a score of an earlier day.
                explanation = listOfNotNull(assessment?.text?.trim()?.takeIf { it.isNotEmpty() && !WellnessScorePresentation.isStale(dto) }),
                contributorsHeading = WellnessScorePresentation.contributorsHeading(dto) ?: localized("What counts here"),
                rows = parts + listOfNotNull(rest?.let(::restRow)),
                breakdownNote = if (parts.isEmpty()) breakdownNote(dto, source) else emptyList(),
                footnotes = if (parts.isEmpty()) listOf(provenanceLine(dto, source)) + listOfNotNull(dto.reason?.takeIf { it.isNotEmpty() }) else emptyList(),
                course = ScoreCourse.of(dto),
                whatIsTitle = InsightsDerivedCopy.whatIsTitle(dto.metric),
                whatIs = InsightsDerivedCopy.whatIs(dto, source),
                caveat = InsightsDerivedCopy.caveat(dto, source),
            )
        }

        private fun weightLine(weight: Double): String = localized("Weight · %@", HLNumberFormat.percent((weight * 100).rounded().toInt()))

        fun row(`for`: WellnessScorePresentation.Contributor, canOpenMood: Boolean) = Row(
            id = `for`.key,
            label = `for`.label,
            // A part without a share only takes points off; "0 %" would say it does not count.
            detail = `for`.gapReason ?: if (`for`.weight == 0.0 && `for`.value != null) localized("insights.score.onlyLowers") else weightLine(`for`.weight),
            valueText = `for`.valueText.ifEmpty { null },
            fraction = `for`.fraction,
            target = if (`for`.key == "mood") Target.Mood.takeIf { canOpenMood } else `for`.deepNavKind?.let(Target::Metric),
        )

        /** The share no row above accounts for, so the shares add up. */
        fun restRow(share: Double) = Row(id = "rest", label = localized("insights.score.rest"), detail = weightLine(share))

        fun breakdownNote(`for`: DerivedMetricDTO, source: ScoreSource): List<String> {
            val estimate = listOfNotNull(localized("insights.scores.estimateNoFactors").takeIf { source.origin == ScoreOrigin.estimate })
            return when {
                source.origin == ScoreOrigin.device && `for`.metric == "STRAIN_SCORE" -> listOfNotNull(WellnessScorePresentation.deviceStrainCaption(`for`), localized("insights.strain.deviceSource"))
                source.origin == ScoreOrigin.device -> listOf(localized("insights.scores.deviceNoFactors"))
                `for`.metric == "STRESS_SCORE" -> estimate + localized("insights.stress.method")
                `for`.metric == "STRAIN_SCORE" -> estimate + localized("insights.strain.method")
                `for`.metric == "RECOVERY_SCORE" -> listOf(localized("insights.recovery.method"))
                else -> emptyList()
            }
        }

        /** The window the score rests on, and for the recovery what stands behind it. */
        fun provenanceLine(`for`: DerivedMetricDTO, source: ScoreSource): String {
            val window = InsightsDerivedCopy.provenanceLine(`for`.provenance)
            if (`for`.metric != "RECOVERY_SCORE") return window
            val backing = when {
                source.origin != ScoreOrigin.device -> localized("insights.provenance.recovery.hrv")
                source.device == MeasurementSource.whoop -> localized("insights.provenance.recovery.whoop")
                else -> WellnessScorePresentation.deviceRecoveryName(source)?.let { localized("insights.provenance.recovery.device %@", it) }
            }
            return listOfNotNull(window, backing).joinToString(", ")
        }

        fun health(score: HealthScore, report: HealthScorePillarReport?, restModeLine: String? = null, history: List<Double>? = null): ScoreDetailModel {
            val headline = listOfNotNull(InsightsHealthScoreContent.comparisonLine(score), score.scoreBasis?.let(HealthScorePresentation::basisLine))
            return ScoreDetailModel(
                id = "HEALTH_SCORE",
                title = localized("Health score"),
                ring = Ring.of(InsightsScoreTileModel.health(score)),
                explanation = listOfNotNull(
                    score.bandSetterLine,
                    headline.joinToString("\n").ifEmpty { null },
                    score.deltaReason?.let { HealthScorePresentation.explanation(it) },
                    restModeLine,
                    InsightsHealthScoreContent.tensionLine(score.tension),
                ),
                contributorsHeading = localized("What counts here"),
                rows = score.composition.orEmpty().map { pillar ->
                    val reported = report?.pillars?.firstOrNull { it.id == pillar }
                    Row(
                        id = pillar.rawValue,
                        label = InsightsHealthScoreContent.pillarTitle(pillar, report),
                        detail = InsightsHealthScoreContent.pillarDetail(pillar, score, report),
                        valueText = InsightsHealthScoreContent.pillarValue(pillar, report),
                        fraction = reported?.score?.let { (it / 100).coerceIn(0.0, 1.0) },
                        // The band the server gave the pillar, never one from its number.
                        tone = HLScoreRingTone.resolve(serverBand = reported?.band, hasValue = reported?.score != null),
                    )
                },
                footnotes = InsightsHealthScoreContent.pillarNotes(score) + report?.reasonLines.orEmpty(),
                course = ScoreCourse.of(history, windowDays = HealthScoreStore.historyDays),
                whatIsTitle = localized("insights.healthScore.whatIs.title"),
                whatIs = localized("insights.healthScore.whatIs.body"),
            )
        }
    }
}

/** The course of a score with the window it covers. There is none below two values. */
data class ScoreCourse(val series: List<Double>, val windowDays: Int) {
    val caption: String get() = localized("insights.scores.historyWindow %lld", windowDays)

    companion object {
        fun of(series: List<Double>?, windowDays: Int): ScoreCourse? = series?.takeIf { it.size >= 2 }?.let { ScoreCourse(it, windowDays) }

        fun of(dto: DerivedMetricDTO): ScoreCourse? = of(dto.value?.series, dto.provenance.windowDays)
    }
}

// inlined: ScoreOrigin, ScoreSource, originScores, source, origin, originBeforeContract, measurementSource, deviceRecoveryName, deviceStrainCaption, estimateTitle, isDeviceStrain: WellnessScorePresentation.kt, below this module
// inlined: estimateNote: breakdownNote
