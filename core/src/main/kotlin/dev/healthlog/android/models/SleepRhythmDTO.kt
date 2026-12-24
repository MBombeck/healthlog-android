package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.decodeRawIfPresent
import dev.healthlog.android.util.safeServerInt
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** `GET /api/sleep/rhythm`: the debt of sleep, the type and the mean. One broken block does not take the others along. */
@Serializable(with = SleepRhythmDTO.Serializer::class)
data class SleepRhythmDTO(
    val sleepDebt: SleepDebtDTO? = null,
    val chronotype: ChronotypeDTO? = null,
    val averagePerNight: AverageSleepDTO? = null,
) {
    val isEmpty: Boolean
        get() = sleepDebt == null && chronotype == null && averagePerNight == null

    internal object Serializer : HandWrittenCodable<SleepRhythmDTO>("SleepRhythmDTO") {
        override fun init(c: KeyedDecodingContainer) = SleepRhythmDTO(
            sleepDebt = c.tryDecode<SleepDebtDTO>("sleepDebt"),
            chronotype = c.tryDecode<ChronotypeDTO>("chronotype"),
            averagePerNight = c.tryDecode<AverageSleepDTO>("averagePerNight"),
        )
    }
}

/** What is still owed now, not a sum of short nights. */
@Serializable(with = SleepDebtDTO.Serializer::class)
data class SleepDebtDTO(
    val state: State,
    val debtMinutes: Int,
    /** The need for the age, against which it is counted. */
    val needMinutes: Int,
    val nightsCounted: Int,
    val windowNights: Int,
    val nightsUntilReady: Int,
    /** `COMPUTED` is the estimate of HealthLog, any other word a device. */
    val source: String? = null,
) {
    enum class State(override val rawValue: String) : RawRepresentable { partial("partial"), ready("ready") }

    val isCaughtUp: Boolean
        get() = state == State.ready && debtMinutes <= 0

    val deviceSource: String?
        get() = source?.takeIf { it.isNotEmpty() && it.uppercase() != "COMPUTED" }

    internal object Serializer : HandWrittenCodable<SleepDebtDTO>("SleepDebtDTO") {
        override fun init(c: KeyedDecodingContainer) = SleepDebtDTO(
            state = c.decodeRawIfPresent<State>("state") ?: State.partial,
            debtMinutes = SleepRhythmDecoding.minutes(c, "debtMinutes") ?: 0,
            needMinutes = SleepRhythmDecoding.minutes(c, "needMinutes") ?: 0,
            nightsCounted = SleepRhythmDecoding.minutes(c, "nightsCounted") ?: 0,
            windowNights = SleepRhythmDecoding.minutes(c, "windowNights") ?: 0,
            nightsUntilReady = SleepRhythmDecoding.minutes(c, "nightsUntilReady") ?: 0,
            source = c.decodeIfPresent<String>("source"),
        )
    }
}

@Serializable(with = AverageSleepDTO.Serializer::class)
data class AverageSleepDTO(val state: State, val averageMinutes: Int, val nightsCounted: Int, val nightsUntilReady: Int) {
    enum class State(override val rawValue: String) : RawRepresentable { partial("partial"), ready("ready") }

    internal object Serializer : HandWrittenCodable<AverageSleepDTO>("AverageSleepDTO") {
        override fun init(c: KeyedDecodingContainer) = AverageSleepDTO(
            state = c.decodeRawIfPresent<State>("state") ?: State.partial,
            averageMinutes = SleepRhythmDecoding.minutes(c, "averageMinutes") ?: 0,
            nightsCounted = SleepRhythmDecoding.minutes(c, "nightsCounted") ?: 0,
            nightsUntilReady = SleepRhythmDecoding.minutes(c, "nightsUntilReady") ?: 0,
        )
    }
}

/** From the middle of the sleep on free days, never from a questionnaire. */
enum class ChronotypeBand(override val rawValue: String) : RawRepresentable {
    extremeEarly("extreme_early"),
    early("early"),
    intermediate("intermediate"),
    late("late"),
    extremeLate("extreme_late"),
    ;

    val displayKey: String
        get() = when (this) {
            extremeEarly -> "sleep.chronotype.band.extremeEarly"
            early -> "sleep.chronotype.band.early"
            intermediate -> "sleep.chronotype.band.intermediate"
            late -> "sleep.chronotype.band.late"
            extremeLate -> "sleep.chronotype.band.extremeLate"
        }
}

@Serializable(with = ChronotypeDTO.Serializer::class)
data class ChronotypeDTO(
    val state: State,
    /** The middle of the sleep on free days, in minutes of the day. */
    val msfMinutes: Int? = null,
    /** The same without the sleep that is made up for. */
    val msfScMinutes: Int? = null,
    /** Null while it is learning, and for a word this app does not know. */
    val band: ChronotypeBand? = null,
    val socialJetlagMinutes: Int? = null,
    val freeNightsCounted: Int = 0,
    val workNightsCounted: Int = 0,
    val freeNightsUntilReady: Int = 0,
) {
    enum class State(override val rawValue: String) : RawRepresentable { learning("learning"), ready("ready") }

    internal object Serializer : HandWrittenCodable<ChronotypeDTO>("ChronotypeDTO") {
        override fun init(c: KeyedDecodingContainer) = ChronotypeDTO(
            state = c.decodeRawIfPresent<State>("state") ?: State.learning,
            msfMinutes = SleepRhythmDecoding.minutes(c, "msfMinutes"),
            msfScMinutes = SleepRhythmDecoding.minutes(c, "msfScMinutes"),
            band = tryOrNull { c.decodeRawIfPresent<ChronotypeBand>("band") },
            socialJetlagMinutes = SleepRhythmDecoding.minutes(c, "socialJetlagMinutes"),
            freeNightsCounted = SleepRhythmDecoding.minutes(c, "freeNightsCounted") ?: 0,
            workNightsCounted = SleepRhythmDecoding.minutes(c, "workNightsCounted") ?: 0,
            freeNightsUntilReady = SleepRhythmDecoding.minutes(c, "freeNightsUntilReady") ?: 0,
        )
    }
}

/** Every number is a whole minute or night, but some come with a fraction. One that cannot be a number is none. */
object SleepRhythmDecoding {
    fun minutes(c: KeyedDecodingContainer, key: String): Int? = c.decodeIfPresent<Double>(key)?.let { safeServerInt(it) }?.toInt()
}
