package dev.healthlog.android.models.cycle

import dev.healthlog.android.util.RawRepresentable

/**
 * The forecast of the server, calculated again on the device for the time
 * without a network. Every number here is the server's; a change belongs into
 * both, or the forecast jumps when the network comes back.
 */
object CyclePredictionEngine {
    data class Tuning(
        /** Completed cycles that count. */
        val historyWindowN: Int = 12,
        val minCyclesToPredict: Int = 2,
        /** Days. The band is never without width. */
        val sigmaFloor: Double = 1.0,
        val madNormalConst: Double = 1.4826,
        val zBand: Double = 1.0,
        val halfWidthMin: Int = 1,
        val halfWidthMax: Int = 14,
        /** Without a completed cycle. */
        val priorsOnlyHalfWidth: Int = 4,
        /** On top with a single one. */
        val coldStartBandBonus: Int = 3,
        val periodWindowN: Int = 6,
        val populationDefaultCycle: Int = 28,
        val populationDefaultPeriod: Int = 5,
        val periodMin: Int = 1,
        val periodMax: Int = 10,
        val lutealDefault: Int = 14,
        val lutealMin: Int = 10,
        val lutealMax: Int = 16,
        /** Days before and after the ovulation. */
        val fertilePre: Int = 5,
        val fertilePost: Int = 1,
        val outlierK: Double = 3.0,
        val outlierKPerimenopause: Double = 4.0,
        val hardCycleMin: Int = 21,
        val hardCycleMax: Int = 60,
        /** From here a cycle is one that was not logged. */
        val missedLogFactor: Double = 1.75,
        val tempShiftCManual: Double = 0.2,
        val tempShiftCPassive: Double = 0.15,
        val halfWidthMultSymptothermal: Double = 0.6,
        val halfWidthMultTempTrend: Double = 0.75,
        val symptothermalAgreeDays: Int = 2,
        val bbtWindow: Int = 40,
        val confidenceMin: Double = 0.05,
        val confidenceMax: Double = 0.98,
        val confidenceLabelLowMax: Double = 0.4,
        val confidenceLabelHighMin: Double = 0.7,
        val adherenceFloor: Double = 0.4,
        val adherenceSlope: Double = 0.6,
        val logSparsityScale: Double = 0.5,
    ) {
        companion object {
            /** What the server uses. */
            val default = Tuning()
        }
    }

    // MARK: - Boundary enums. The server's words travel as text; these are read from it.

    enum class FlowLevel(override val rawValue: String) : RawRepresentable {
        none("NONE"),
        spotting("SPOTTING"),
        light("LIGHT"),
        medium("MEDIUM"),
        heavy("HEAVY"),
        ;

        val isBleeding: Boolean
            get() = when (this) {
                spotting, light, medium, heavy -> true
                none -> false
            }
    }

    enum class OvulationTest(override val rawValue: String) : RawRepresentable {
        negative("NEGATIVE"),
        positiveLHSurge("POSITIVE_LH_SURGE"),
        estrogenSurge("ESTROGEN_SURGE"),
        indeterminate("INDETERMINATE"),
    }

    enum class CervicalMucus(override val rawValue: String) : RawRepresentable {
        dry("DRY"),
        sticky("STICKY"),
        creamy("CREAMY"),
        watery("WATERY"),
        eggWhite("EGG_WHITE"),
    }

    enum class CyclePhase(override val rawValue: String) : RawRepresentable {
        menstrual("MENSTRUAL"),
        follicular("FOLLICULAR"),
        ovulatory("OVULATORY"),
        luteal("LUTEAL"),
    }

    enum class PredictionMethod(override val rawValue: String) : RawRepresentable {
        calendar("CALENDAR"),
        symptothermal("SYMPTOTHERMAL"),
        temperatureTrend("TEMPERATURE_TREND"),
        blended("BLENDED"),
    }

    enum class CycleTrackingGoal(override val rawValue: String) : RawRepresentable {
        generalHealth("GENERAL_HEALTH"),
        avoidPregnancy("AVOID_PREGNANCY"),
        tryingToConceive("TRYING_TO_CONCEIVE"),
        perimenopause("PERIMENOPAUSE"),
        off("OFF"),
    }

    enum class ConfidenceLabel(override val rawValue: String) : RawRepresentable {
        low("low"),
        medium("medium"),
        high("high"),
    }

    // MARK: - Input contracts. Every day is `YYYY-MM-DD`.

    data class CycleInput(
        val startDate: String,
        val endDate: String? = null,
        val periodEndDate: String? = null,
        val ovulationDate: String? = null,
        val ovulationConfirmed: Boolean = false,
    )

    data class DayLogInput(
        val date: String,
        val flow: FlowLevel? = null,
        val basalBodyTempC: Double? = null,
        val ovulationTest: OvulationTest? = null,
        val cervicalMucus: CervicalMucus? = null,
    )

    /** A temperature somebody's watch took at night. */
    data class NightlyTempInput(val date: String, val valueC: Double)

    data class CycleProfileInput(
        val goal: CycleTrackingGoal = CycleTrackingGoal.generalHealth,
        val typicalCycleLength: Int? = null,
        val typicalPeriodLength: Int? = null,
        val lutealPhaseLength: Int? = null,
        val predictionEnabled: Boolean = true,
        val rawChartMode: Boolean = false,
    )

    // MARK: - Types that Swift declares in the extensions of the engine

    /** One cycle whose days are named. From `CyclePredictionEngine+Phase.swift`. */
    data class PhaseCycle(
        val startDate: String,
        /** The first day of the next one, not counted here. */
        val nextStart: String,
        val ovulationDate: String? = null,
        val periodLength: Int? = null,
        val lutealLength: Int? = null,
    )

    data class DayPhase(val phase: CyclePhase?, val dayOfCycle: Int?)

    data class DatedPhase(val date: String, val phase: CyclePhase?, val dayOfCycle: Int?)

    /** From `CyclePredictionEngine+Prediction.swift`. */
    data class Prediction(
        val method: PredictionMethod,
        val nextPeriodStart: String,
        val nextPeriodStartLow: String,
        val nextPeriodStartHigh: String,
        val predictedPeriodLength: Int,
        val fertileWindowStart: String?,
        val fertileWindowEnd: String?,
        val predictedOvulation: String?,
        val ovulationConfirmed: Boolean,
        /** 0.05 to 0.98. */
        val confidence: Double,
        val confidenceLabel: ConfidenceLabel,
        val cyclesObserved: Int,
        /** Fewer than three. */
        val stillLearning: Boolean,
        val estimatedCycleLength: Int,
        val estimatedCycleSd: Double,
    )

    internal data class LengthEstimate(
        val lengthFractional: Double,
        val lengthRounded: Int,
        val sigma: Double,
        val cv: Double,
        val cyclesObserved: Int,
    )

    internal data class AdherenceFactors(val cAdherence: Double, val logSparsity: Double)
}
