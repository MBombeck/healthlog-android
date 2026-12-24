package dev.healthlog.android.models.cycle

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlinx.serialization.Serializable

enum class CycleVerdictState(override val rawValue: String) : RawRepresentable {
    inCycle("IN_CYCLE"),
    overdue("OVERDUE"),
    insufficientData("INSUFFICIENT_DATA"),
}

/** How much of the ring a phase fills. */
@Serializable(with = CyclePhaseSpanDTO.Serializer::class)
data class CyclePhaseSpanDTO(val phase: String, val fraction: Double) {
    val phaseValue: CyclePhaseValue?
        get() = CyclePredictionEngine.CyclePhase.entries.fromRawValue(phase)

    internal object Serializer : HandWrittenCodable<CyclePhaseSpanDTO>("CyclePhaseSpanDTO") {
        override fun init(c: KeyedDecodingContainer) =
            CyclePhaseSpanDTO(phase = c.decodeIfPresent<String>("phase").orEmpty(), fraction = c.decodeIfPresent<Double>("fraction") ?: 0.0)

        override fun encode(value: CyclePhaseSpanDTO, c: KeyedEncodingContainer) {
            c.encode(value.phase, "phase")
            c.encode(value.fraction, "fraction")
        }
    }
}

@Serializable(with = CycleVerdictFertileWindow.Serializer::class)
data class CycleVerdictFertileWindow(val start: String?, val end: String?, val active: Boolean) {
    internal object Serializer : HandWrittenCodable<CycleVerdictFertileWindow>("CycleVerdictFertileWindow") {
        override fun init(c: KeyedDecodingContainer) = CycleVerdictFertileWindow(
            start = c.decodeIfPresent<String>("start"),
            end = c.decodeIfPresent<String>("end"),
            active = c.decodeIfPresent<Boolean>("active") ?: false,
        )

        override fun encode(value: CycleVerdictFertileWindow, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.start, "start")
            c.encodeIfPresent(value.end, "end")
            c.encode(value.active, "active")
        }
    }
}

/** Where somebody stands in the cycle, resolved by the server. The app adds no judgement of its own. */
@Serializable(with = CycleVerdictDTO.Serializer::class)
data class CycleVerdictDTO(
    val state: String,
    /** Counted from one. Null while the period is overdue. */
    val dayOfCycle: Int?,
    val cycleLength: Int?,
    val phase: String?,
    val spans: List<CyclePhaseSpanDTO>,
    /** Also while the period is overdue. */
    val cycleStartDate: String?,
    val overdueDays: Int?,
    val daysUntilNext: Int?,
    val fertileWindow: CycleVerdictFertileWindow,
) {
    val stateValue: CycleVerdictState?
        get() = CycleVerdictState.entries.fromRawValue(state)
    val phaseValue: CyclePhaseValue?
        get() = CyclePredictionEngine.CyclePhase.entries.fromRawValue(phase)

    internal object Serializer : HandWrittenCodable<CycleVerdictDTO>("CycleVerdictDTO") {
        override fun init(c: KeyedDecodingContainer) = CycleVerdictDTO(
            state = c.decodeIfPresent<String>("state") ?: CycleVerdictState.insufficientData.rawValue,
            dayOfCycle = c.decodeIfPresent<Int>("dayOfCycle"),
            cycleLength = c.decodeIfPresent<Int>("cycleLength"),
            phase = c.decodeIfPresent<String>("phase"),
            spans = c.decodeIfPresent<List<CyclePhaseSpanDTO>>("spans").orEmpty(),
            cycleStartDate = c.decodeIfPresent<String>("cycleStartDate"),
            overdueDays = c.decodeIfPresent<Int>("overdueDays"),
            daysUntilNext = c.decodeIfPresent<Int>("daysUntilNext"),
            fertileWindow = c.decodeIfPresent<CycleVerdictFertileWindow>("fertileWindow") ?: CycleVerdictFertileWindow(null, null, active = false),
        )

        override fun encode(value: CycleVerdictDTO, c: KeyedEncodingContainer) {
            c.encode(value.state, "state")
            c.encodeIfPresent(value.dayOfCycle, "dayOfCycle")
            c.encodeIfPresent(value.cycleLength, "cycleLength")
            c.encodeIfPresent(value.phase, "phase")
            c.encode(value.spans, "spans")
            c.encodeIfPresent(value.cycleStartDate, "cycleStartDate")
            c.encodeIfPresent(value.overdueDays, "overdueDays")
            c.encodeIfPresent(value.daysUntilNext, "daysUntilNext")
            c.encode(value.fertileWindow, "fertileWindow")
        }
    }
}

/** The last verdict with the moment it was made, kept for the time without a network. */
@Serializable(with = CycleVerdictSnapshot.Serializer::class)
data class CycleVerdictSnapshot(val verdict: CycleVerdictDTO, val asOf: Instant) {
    /** How long it stays true, read from the verdict itself. */
    sealed interface Horizon {
        /** Does not become wrong with age. */
        data object OpenEnded : Horizon

        data class Days(val limit: Int) : Horizon
    }

    val horizon: Horizon
        get() = when (verdict.stateValue) {
            CycleVerdictState.overdue, CycleVerdictState.insufficientData -> Horizon.OpenEnded
            CycleVerdictState.inCycle, null -> {
                val until = verdict.daysUntilNext
                val length = verdict.cycleLength
                val day = verdict.dayOfCycle
                when {
                    until != null && until >= 0 -> Horizon.Days(until)
                    length != null && day != null && length > day -> Horizon.Days(length - day)
                    else -> Horizon.Days(0)
                }
            }
        }

    /** A plain stretch of time, whatever the zone. */
    fun elapsedDays(now: Instant = HLClock.now()): Int = maxOf(0, (now.timeIntervalSince(asOf) / 86_400).toInt())

    fun isShowable(now: Instant = HLClock.now()): Boolean = when (val horizon = horizon) {
        Horizon.OpenEnded -> true
        is Horizon.Days -> elapsedDays(now) <= horizon.limit
    }

    internal object Serializer : HandWrittenCodable<CycleVerdictSnapshot>("CycleVerdictSnapshot") {
        override fun init(c: KeyedDecodingContainer) = CycleVerdictSnapshot(verdict = c.decode<CycleVerdictDTO>("verdict"), asOf = c.decodeDate("asOf"))

        override fun encode(value: CycleVerdictSnapshot, c: KeyedEncodingContainer) {
            c.encode(value.verdict, "verdict")
            c.encodeDate(value.asOf, "asOf")
        }
    }
}
