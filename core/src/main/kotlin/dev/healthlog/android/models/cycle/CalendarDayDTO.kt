package dev.healthlog.android.models.cycle

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** One day of the calendar: what was noted and what is forecast. */
@Serializable(with = CalendarDayDTO.Serializer::class)
data class CalendarDayDTO(
    /** `YYYY-MM-DD` */
    val date: String,
    val phase: String? = null,
    val isPredictedPeriod: Boolean = false,
    val isFertileWindow: Boolean = false,
    val isPredictedOvulation: Boolean = false,
    val isPeriodLogged: Boolean = false,
    val isCycleStart: Boolean = false,
    /** Which day of its cycle this is, counted from one. Null from an older server. */
    val cycleDay: Int? = null,
    /** Whether a period may end on this day. Null from an older server. */
    val periodEndable: Boolean? = null,
    val flow: String? = null,
    val hasSymptoms: Boolean = false,
    val confidence: Double = 0.0,
    val basalBodyTempC: Double? = null,
    val temperatureExcluded: Boolean = false,
    val ovulationTest: String? = null,
    val cervicalMucus: String? = null,
    val cervixPosition: String? = null,
    val cervixFirmness: String? = null,
    val cervixOpening: String? = null,
    val intermenstrualBleeding: Boolean = false,
    val sexualActivity: Boolean = false,
    val pregnancyTest: String? = null,
    val progesteroneTest: String? = null,
    val contraceptive: String? = null,
    /** The note itself is only in the log of the day. */
    val hasNote: Boolean = false,
) {
    val id: String
        get() = date
    val phaseValue: CyclePhaseValue?
        get() = CyclePredictionEngine.CyclePhase.entries.fromRawValue(phase)
    val flowLevel: CycleFlowLevel?
        get() = CyclePredictionEngine.FlowLevel.entries.fromRawValue(flow)
    val cervixPositionValue: CycleCervixPosition?
        get() = CycleCervixPosition.entries.fromRawValue(cervixPosition)
    val cervixFirmnessValue: CycleCervixFirmness?
        get() = CycleCervixFirmness.entries.fromRawValue(cervixFirmness)
    val cervixOpeningValue: CycleCervixOpening?
        get() = CycleCervixOpening.entries.fromRawValue(cervixOpening)

    internal object Serializer : HandWrittenCodable<CalendarDayDTO>("CalendarDayDTO") {
        override fun init(c: KeyedDecodingContainer) = CalendarDayDTO(
            date = c.decodeIfPresent<String>("date").orEmpty(),
            phase = c.decodeIfPresent<String>("phase"),
            isPredictedPeriod = c.decodeIfPresent<Boolean>("isPredictedPeriod") ?: false,
            isFertileWindow = c.decodeIfPresent<Boolean>("isFertileWindow") ?: false,
            isPredictedOvulation = c.decodeIfPresent<Boolean>("isPredictedOvulation") ?: false,
            isPeriodLogged = c.decodeIfPresent<Boolean>("isPeriodLogged") ?: false,
            isCycleStart = tryOrNull { c.decodeIfPresent<Boolean>("isCycleStart") } ?: false,
            // A broken value reads as "not sent" and never costs the day.
            cycleDay = tryOrNull { c.decodeIfPresent<Int>("cycleDay") },
            periodEndable = tryOrNull { c.decodeIfPresent<Boolean>("periodEndable") },
            flow = c.decodeIfPresent<String>("flow"),
            hasSymptoms = c.decodeIfPresent<Boolean>("hasSymptoms") ?: false,
            confidence = c.decodeIfPresent<Double>("confidence") ?: 0.0,
            basalBodyTempC = c.decodeIfPresent<Double>("basalBodyTempC"),
            temperatureExcluded = c.decodeIfPresent<Boolean>("temperatureExcluded") ?: false,
            ovulationTest = c.decodeIfPresent<String>("ovulationTest"),
            cervicalMucus = c.decodeIfPresent<String>("cervicalMucus"),
            cervixPosition = c.decodeIfPresent<String>("cervixPosition"),
            cervixFirmness = c.decodeIfPresent<String>("cervixFirmness"),
            cervixOpening = c.decodeIfPresent<String>("cervixOpening"),
            intermenstrualBleeding = tryOrNull { c.decodeIfPresent<Boolean>("intermenstrualBleeding") } ?: false,
            sexualActivity = tryOrNull { c.decodeIfPresent<Boolean>("sexualActivity") } ?: false,
            pregnancyTest = tryOrNull { c.decodeIfPresent<String>("pregnancyTest") },
            progesteroneTest = tryOrNull { c.decodeIfPresent<String>("progesteroneTest") },
            contraceptive = tryOrNull { c.decodeIfPresent<String>("contraceptive") },
            hasNote = tryOrNull { c.decodeIfPresent<Boolean>("hasNote") } ?: false,
        )

        override fun encode(value: CalendarDayDTO, c: KeyedEncodingContainer) {
            c.encode(value.date, "date")
            c.encodeIfPresent(value.phase, "phase")
            c.encode(value.isPredictedPeriod, "isPredictedPeriod")
            c.encode(value.isFertileWindow, "isFertileWindow")
            c.encode(value.isPredictedOvulation, "isPredictedOvulation")
            c.encode(value.isPeriodLogged, "isPeriodLogged")
            c.encode(value.isCycleStart, "isCycleStart")
            c.encodeIfPresent(value.cycleDay, "cycleDay")
            c.encodeIfPresent(value.periodEndable, "periodEndable")
            c.encodeIfPresent(value.flow, "flow")
            c.encode(value.hasSymptoms, "hasSymptoms")
            c.encode(value.confidence, "confidence")
            c.encodeIfPresent(value.basalBodyTempC, "basalBodyTempC")
            c.encode(value.temperatureExcluded, "temperatureExcluded")
            c.encodeIfPresent(value.ovulationTest, "ovulationTest")
            c.encodeIfPresent(value.cervicalMucus, "cervicalMucus")
            c.encodeIfPresent(value.cervixPosition, "cervixPosition")
            c.encodeIfPresent(value.cervixFirmness, "cervixFirmness")
            c.encodeIfPresent(value.cervixOpening, "cervixOpening")
            c.encode(value.intermenstrualBleeding, "intermenstrualBleeding")
            c.encode(value.sexualActivity, "sexualActivity")
            c.encodeIfPresent(value.pregnancyTest, "pregnancyTest")
            c.encodeIfPresent(value.progesteroneTest, "progesteroneTest")
            c.encodeIfPresent(value.contraceptive, "contraceptive")
            c.encode(value.hasNote, "hasNote")
        }
    }
}

/** What the sheet may say about the chosen day. */
data class CycleCaptureDayContext(val cycleDay: Int?, val offersPeriodEnd: Boolean) {
    companion object {
        /** A day of a newer server answers for itself; an older one leaves the end open everywhere. */
        fun of(date: String, days: List<CalendarDayDTO>): CycleCaptureDayContext {
            val day = days.lastOrNull { it.date == date }
            return CycleCaptureDayContext(day?.cycleDay, offersPeriodEnd = day?.periodEndable ?: days.none { it.periodEndable != null })
        }
    }
}
