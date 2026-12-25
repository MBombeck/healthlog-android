package dev.healthlog.android.screens.insights.sub

import dev.healthlog.android.screens.cycle.CyclePhaseExplainer
import dev.healthlog.android.screens.cycle.CycleScreenModel
import dev.healthlog.android.designsystem.HLCycleRing
import dev.healthlog.android.designsystem.HLScoreRingLockup
import dev.healthlog.android.designsystem.HLScoreRingTone
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.healthScore
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.models.HealthScore
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.cycle.CyclePredictionDTO
import dev.healthlog.android.models.cycle.CycleVerdictDTO
import dev.healthlog.android.screens.insights.InsightsDerivedCopy
import dev.healthlog.android.screens.insights.InsightsScoreCardDetail
import dev.healthlog.android.screens.insights.ScoreOrigin
import dev.healthlog.android.screens.insights.WellnessScorePresentation
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized

/** One score of the row at the head of the insights, resolved for display. */
data class InsightsScoreTileModel(
    val id: String,
    val name: String,
    val dial: Dial,
    /** The one short line under the name. */
    val line: String? = null,
    /** What is spoken before the word of the band. */
    val statement: String,
    val spokenDetail: String? = null,
    val destination: Destination,
) {
    sealed interface Dial {
        data class Score(val fraction: Double, val value: String?, val tone: HLScoreRingTone, val isLoad: Boolean) : Dial
        data class Cycle(val ring: HLCycleRing.Model, val day: String) : Dial
    }

    sealed interface Destination {
        data class Score(val detail: InsightsScoreCardDetail) : Destination
        data object Cycle : Destination
    }

    val spokenLabel: String
        get() = when (dial) {
            is Dial.Score -> HLScoreRingLockup.spokenLabel(statement, tone = dial.tone, isLoad = dial.isLoad, detail = spokenDetail)
            is Dial.Cycle -> listOfNotNull(statement, spokenDetail).joinToString(", ")
        }

    companion object {
        const val cycleID = "CYCLE"

        /** The short name of the server where it sends one, else the full name. The app keeps no short form of its own. */
        fun name(shortLabel: String?, shortLabels: Boolean, fallback: String): String = shortLabel?.trim()?.takeIf { shortLabels && it.isNotEmpty() } ?: fallback

        fun line(tone: HLScoreRingTone, origin: ScoreOrigin): String? = when {
            tone == HLScoreRingTone.NotToday -> localized("insights.derived.scoreRing.notToday")
            tone != HLScoreRingTone.Empty && origin == ScoreOrigin.device -> origin.label
            else -> null
        }

        fun cycleDayLine(day: Int, length: Int): String = localized("insights.scores.cycleDayOf %lld %lld", day, length)

        fun derived(
            dto: DerivedMetricDTO,
            contract: Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.scoreOrigin),
            shortLabels: Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.insightsScoreShortLabels),
            calendar: Calendar = Calendar.current,
            language: AppLanguage = AppLanguage.current,
        ): InsightsScoreTileModel {
            val origin = WellnessScorePresentation.origin(dto, contract)
            val stale = WellnessScorePresentation.isStale(dto)
            // A strain measured by a device stands on the scale of the device.
            val device = dto.value?.device?.takeIf { !stale && dto.metric == "STRAIN_SCORE" }
            val tone = if (device == null) WellnessScorePresentation.ringTone(dto) else HLScoreRingTone.Neutral
            val title = InsightsDerivedCopy.title(dto.metric)
            val spokenTitle = when (origin) {
                ScoreOrigin.estimate -> WellnessScorePresentation.estimateTitle(dto.metric)
                ScoreOrigin.device -> listOfNotNull(title, origin.label).joinToString(", ")
                ScoreOrigin.healthLog -> title
            }
            val value = when {
                device != null -> HLNumberFormat.decimal(device.value, fractionDigits = 1)
                stale -> null
                else -> WellnessScorePresentation.scoreValueText(dto)
            }
            val fraction = when {
                device != null -> if (device.scaleMax > 0) (device.value / device.scaleMax).coerceIn(0.0, 1.0) else 0.0
                stale -> 0.0
                else -> WellnessScorePresentation.ringFraction(dto) ?: 0.0
            }
            return InsightsScoreTileModel(
                id = dto.metric,
                name = name(shortLabel = dto.shortLabel ?: dto.value?.shortLabel?.raw, shortLabels, fallback = title),
                dial = Dial.Score(fraction, value, tone, isLoad = WellnessScorePresentation.isLoad(dto)),
                line = line(tone, origin),
                statement = if (device != null || stale) spokenTitle else localized("%@ %@ of 100", spokenTitle, value ?: HLValueFormat.placeholder),
                spokenDetail = when {
                    device != null -> WellnessScorePresentation.deviceStrainCaption(dto)
                    stale -> WellnessScorePresentation.lastOnText(dto, calendar, language)
                    else -> null
                },
                destination = Destination.Score(InsightsScoreCardDetail.Derived(dto)),
            )
        }

        fun health(score: HealthScore, shortLabels: Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.insightsScoreShortLabels)): InsightsScoreTileModel {
            val title = localized("Health score")
            val tone = HLScoreRingTone.healthScore(score.ringBand)
            return InsightsScoreTileModel(
                id = "HEALTH_SCORE",
                name = name(score.shortLabel, shortLabels, fallback = title),
                dial = Dial.Score((score.score / 100.0).coerceIn(0.0, 1.0), score.score.toString(), tone, isLoad = false),
                line = line(tone, ScoreOrigin.healthLog),
                statement = localized("%@ %@ of 100", title, score.score.toString()),
                destination = Destination.Score(InsightsScoreCardDetail.HealthScore),
            )
        }

        /** The day of the cycle. While the app still learns the cycle the ring shows no fertile days. */
        fun cycle(verdict: CycleVerdictDTO, prediction: CyclePredictionDTO?, stillLearning: Boolean): InsightsScoreTileModel? {
            val day = verdict.dayOfCycle ?: return null
            val phase = CycleScreenModel.phase(verdict) ?: return null
            val ring = CycleScreenModel.ringModel(verdict, prediction, centerTitle = "", centerSubtitle = "", suppressFertility = stillLearning) ?: return null
            val name = localized("cycle.home.title")
            val line = cycleDayLine(day, length = ring.cycleLengthDays)
            return InsightsScoreTileModel(
                id = cycleID, name = name, dial = Dial.Cycle(ring, day.toString()), line = line, statement = "$name, $line",
                spokenDetail = localized(CyclePhaseExplainer.nameKey(phase)), destination = Destination.Cycle,
            )
        }
    }
}
