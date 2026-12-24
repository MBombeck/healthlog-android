package dev.healthlog.android.models.lifecircumstances

import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

// The shapes of the six answers. Each is of schema 1 with a fixed set of keys,
// and every question may stay without an answer: null, or an empty list. The
// server wants every key, so a missing answer goes out as null.
//
// An answer this app cannot read in full, because its schema is another or it
// has a word this app does not know, is never read in part. It becomes
// `LifeFactValue.Unsupported`, is not shown as an answer and is not written over.

object LifeFactSchema {
    /** The one this app reads and writes. */
    const val current = 1
}

/** A month of a year, `YYYY-MM`. What a person or the server says goes through [of], which refuses what is no month. */
@Serializable(with = LifeYearMonth.Serializer::class)
data class LifeYearMonth(val year: Int, val month: Int) : Comparable<LifeYearMonth> {
    val wire: String get() = "%04d-%02d".format(Locale.ROOT, year, month)

    /** The middle of the month, so no zone moves it into another. */
    fun date(calendar: Calendar = Calendar.current): Instant = LocalDate.of(year, month, 15).atTime(12, 0).atZone(calendar.timeZone).toInstant()

    override fun compareTo(other: LifeYearMonth): Int = compareValuesBy(this, other, { it.year }, { it.month })

    companion object {
        private val pattern = Regex("([0-9]{4})-(0[1-9]|1[0-2])")

        /** Null for what is no month. */
        fun of(year: Int, month: Int): LifeYearMonth? = if (month in 1..12 && year in 1000..9999) LifeYearMonth(year, month) else null

        fun of(wire: String): LifeYearMonth? = pattern.matchEntire(wire)?.destructured?.let { (year, month) -> of(year.toInt(), month.toInt()) }

        /** The month [date] falls in, in the zone of [calendar]. */
        fun of(date: Instant = HLClock.now(), calendar: Calendar = Calendar.current): LifeYearMonth = calendar.day(date).let { LifeYearMonth(it.year, it.monthValue) }
    }

    internal object Serializer : KSerializer<LifeYearMonth> {
        override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.LifeYearMonth", PrimitiveKind.STRING)
        override fun deserialize(decoder: Decoder): LifeYearMonth = of(wire = decoder.decodeString()) ?: throw SerializationException("Not YYYY-MM")
        override fun serialize(encoder: Encoder, value: LifeYearMonth) = encoder.encodeString(value.wire)
    }
}

@Serializable
enum class LifeTobaccoProduct(override val rawValue: String) : RawRepresentable {
    cigarettes("cigarettes"),

    @SerialName("cigars_pipe")
    cigarsPipe("cigars_pipe"),

    @SerialName("e_cigarette")
    eCigarette("e_cigarette"),

    @SerialName("heated_tobacco")
    heatedTobacco("heated_tobacco"),

    @SerialName("snus_pouches")
    snusPouches("snus_pouches"),
}

@Serializable
enum class LifeWorkSituation(override val rawValue: String) : RawRepresentable { none("none"), indoor("indoor"), outdoor("outdoor"), mixed("mixed") }

@Serializable
enum class LifeWorkPhysicalNature(override val rawValue: String) : RawRepresentable {
    @SerialName("mostly_sitting")
    mostlySitting("mostly_sitting"),

    @SerialName("standing_walking")
    standingWalking("standing_walking"),

    @SerialName("heavy_physical")
    heavyPhysical("heavy_physical"),
}

@Serializable
enum class LifeWorkExposure(override val rawValue: String) : RawRepresentable {
    heat("heat"),
    cold("cold"),
    dust("dust"),

    @SerialName("fumes_solvents")
    fumesSolvents("fumes_solvents"),
    noise("noise"),
}

@Serializable
enum class LifeDietPattern(override val rawValue: String) : RawRepresentable {
    mixed("mixed"),
    vegetarian("vegetarian"),
    vegan("vegan"),
    pescetarian("pescetarian"),
    other("other"),
}

@Serializable
enum class LifeDietSpecific(override val rawValue: String) : RawRepresentable {
    @SerialName("intermittent_fasting")
    intermittentFasting("intermittent_fasting"),

    @SerialName("low_carb")
    lowCarb("low_carb"),

    @SerialName("prescribed_diet")
    prescribedDiet("prescribed_diet"),
}

@Serializable
enum class LifeLatestCaffeine(override val rawValue: String) : RawRepresentable {
    @SerialName("before_12")
    before12("before_12"),

    @SerialName("12_15")
    noonTo15("12_15"),

    @SerialName("15_18")
    afternoon15To18("15_18"),

    @SerialName("after_18")
    after18("after_18"),
}

@Serializable
enum class LifeHealthGoal(override val rawValue: String) : RawRepresentable {
    weight("weight"),

    @SerialName("blood_pressure")
    bloodPressure("blood_pressure"),

    @SerialName("blood_sugar")
    bloodSugar("blood_sugar"),
    sleep("sleep"),
    fitness("fitness"),

    @SerialName("stress_recovery")
    stressRecovery("stress_recovery"),

    @SerialName("medication_routine")
    medicationRoutine("medication_routine"),

    @SerialName("quit_smoking")
    quitSmoking("quit_smoking"),

    @SerialName("less_alcohol")
    lessAlcohol("less_alcohol"),
    ;

    companion object {
        /** The server keeps no more. */
        const val maximum = 3
    }
}

/** 1 is Monday, 7 is Sunday. */
@Serializable(with = LifeWeekday.Serializer::class)
enum class LifeWeekday(val rawValue: Int) {
    monday(1),
    tuesday(2),
    wednesday(3),
    thursday(4),
    friday(5),
    saturday(6),
    sunday(7),
    ;

    internal object Serializer : KSerializer<LifeWeekday> {
        override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.LifeWeekday", PrimitiveKind.INT)
        override fun deserialize(decoder: Decoder): LifeWeekday =
            decoder.decodeInt().let { raw -> entries.firstOrNull { it.rawValue == raw } ?: throw SerializationException("No weekday $raw") }

        override fun serialize(encoder: Encoder, value: LifeWeekday) = encoder.encodeInt(value.rawValue)
    }
}

/** An answer that is an object of schema 1. Another schema is not read, and every key is written. */
internal abstract class LifeAnswerSerializer<T : Any>(name: String) : HandWrittenCodable<T>(name) {
    protected abstract fun answers(c: KeyedDecodingContainer): T

    protected abstract fun write(value: T, c: KeyedEncodingContainer)

    final override fun init(c: KeyedDecodingContainer): T {
        val schema = c.decode<Int>("schema")
        if (schema != LifeFactSchema.current) throw SerializationException("schema $schema")
        return answers(c)
    }

    final override fun encode(value: T, c: KeyedEncodingContainer) {
        c.encode(LifeFactSchema.current, "schema")
        write(value, c)
    }

    protected inline fun <reified V : Any> KeyedEncodingContainer.encodeOrNil(value: V?, name: String) = if (value == null) encodeNil(name) else encode(value, name)
}

@Serializable(with = LifeTobaccoDetail.Serializer::class)
data class LifeTobaccoDetail(
    val products: List<LifeTobaccoProduct> = emptyList(),
    /** Only with cigarettes. */
    val cigarettesPerDay: Int? = null,
    val startYear: Int? = null,
    /** Asked only of someone who stopped. */
    val quitMonth: LifeYearMonth? = null,
    val secondhandSmoke: Boolean? = null,
) {
    val isEmpty: Boolean get() = this == empty

    companion object {
        val empty = LifeTobaccoDetail()
        val cigarettesRange = 1..100
        const val earliestStartYear = 1900
    }

    internal object Serializer : LifeAnswerSerializer<LifeTobaccoDetail>("LifeTobaccoDetail") {
        override fun answers(c: KeyedDecodingContainer) = LifeTobaccoDetail(
            products = c.decode<List<LifeTobaccoProduct>>("products"),
            cigarettesPerDay = c.decodeIfPresent<Int>("cigarettesPerDay"),
            startYear = c.decodeIfPresent<Int>("startYear"),
            quitMonth = c.decodeIfPresent<LifeYearMonth>("quitMonth"),
            secondhandSmoke = c.decodeIfPresent<Boolean>("secondhandSmoke"),
        )

        override fun write(value: LifeTobaccoDetail, c: KeyedEncodingContainer) {
            c.encode(value.products, "products")
            c.encodeOrNil(value.cigarettesPerDay, "cigarettesPerDay")
            c.encodeOrNil(value.startYear, "startYear")
            c.encodeOrNil(value.quitMonth, "quitMonth")
            c.encodeOrNil(value.secondhandSmoke, "secondhandSmoke")
        }
    }
}

@Serializable(with = LifeActivityHabit.Serializer::class)
data class LifeActivityHabit(
    /** 0 to 7 */
    val moderateDaysPerWeek: Int? = null,
    /** 0 to 600 */
    val moderateMinutesPerDay: Int? = null,
    /** 0 to 24, in half hours */
    val sittingHoursWorkday: Double? = null,
) {
    val isEmpty: Boolean get() = this == empty

    companion object {
        val empty = LifeActivityHabit()
    }

    internal object Serializer : LifeAnswerSerializer<LifeActivityHabit>("LifeActivityHabit") {
        override fun answers(c: KeyedDecodingContainer) = LifeActivityHabit(
            moderateDaysPerWeek = c.decodeIfPresent<Int>("moderateDaysPerWeek"),
            moderateMinutesPerDay = c.decodeIfPresent<Int>("moderateMinutesPerDay"),
            sittingHoursWorkday = c.decodeIfPresent<Double>("sittingHoursWorkday"),
        )

        override fun write(value: LifeActivityHabit, c: KeyedEncodingContainer) {
            c.encodeOrNil(value.moderateDaysPerWeek, "moderateDaysPerWeek")
            c.encodeOrNil(value.moderateMinutesPerDay, "moderateMinutesPerDay")
            c.encodeOrNil(value.sittingHoursWorkday, "sittingHoursWorkday")
        }
    }
}

@Serializable(with = LifeWorkContext.Serializer::class)
data class LifeWorkContext(
    val situation: LifeWorkSituation? = null,
    val physicalNature: LifeWorkPhysicalNature? = null,
    /** Asked only of someone who works in shifts. */
    val nightWork: Boolean? = null,
    val exposures: List<LifeWorkExposure> = emptyList(),
) {
    val isEmpty: Boolean get() = this == empty

    companion object {
        val empty = LifeWorkContext()
    }

    internal object Serializer : LifeAnswerSerializer<LifeWorkContext>("LifeWorkContext") {
        override fun answers(c: KeyedDecodingContainer) = LifeWorkContext(
            situation = c.decodeIfPresent<LifeWorkSituation>("situation"),
            physicalNature = c.decodeIfPresent<LifeWorkPhysicalNature>("physicalNature"),
            nightWork = c.decodeIfPresent<Boolean>("nightWork"),
            exposures = c.decode<List<LifeWorkExposure>>("exposures"),
        )

        override fun write(value: LifeWorkContext, c: KeyedEncodingContainer) {
            c.encodeOrNil(value.situation, "situation")
            c.encodeOrNil(value.physicalNature, "physicalNature")
            c.encodeOrNil(value.nightWork, "nightWork")
            c.encode(value.exposures, "exposures")
        }
    }
}

@Serializable(with = LifeFreeWeekdays.Serializer::class)
data class LifeFreeWeekdays(val days: List<LifeWeekday> = emptyList()) {
    val isEmpty: Boolean get() = days.isEmpty()

    companion object {
        val empty = LifeFreeWeekdays()
    }

    internal object Serializer : LifeAnswerSerializer<LifeFreeWeekdays>("LifeFreeWeekdays") {
        override fun answers(c: KeyedDecodingContainer) = LifeFreeWeekdays(days = c.decode<List<LifeWeekday>>("days"))
        override fun write(value: LifeFreeWeekdays, c: KeyedEncodingContainer) = c.encode(value.days.sorted(), "days")
    }
}

@Serializable(with = LifeHabits.Serializer::class)
data class LifeHabits(
    val napRegularly: Boolean? = null,
    val snoringReported: Boolean? = null,
    val dietPattern: LifeDietPattern? = null,
    val dietSpecifics: List<LifeDietSpecific> = emptyList(),
    /** 0 to 7 */
    val lateMealsPerWeek: Int? = null,
    /** 0 to 15 */
    val fruitVegPortionsPerDay: Int? = null,
    /** 0 to 20 */
    val caffeineDrinksPerDay: Int? = null,
    val latestCaffeine: LifeLatestCaffeine? = null,
) {
    val isEmpty: Boolean get() = this == empty

    companion object {
        val empty = LifeHabits()
    }

    internal object Serializer : LifeAnswerSerializer<LifeHabits>("LifeHabits") {
        override fun answers(c: KeyedDecodingContainer) = LifeHabits(
            napRegularly = c.decodeIfPresent<Boolean>("napRegularly"),
            snoringReported = c.decodeIfPresent<Boolean>("snoringReported"),
            dietPattern = c.decodeIfPresent<LifeDietPattern>("dietPattern"),
            dietSpecifics = c.decode<List<LifeDietSpecific>>("dietSpecifics"),
            lateMealsPerWeek = c.decodeIfPresent<Int>("lateMealsPerWeek"),
            fruitVegPortionsPerDay = c.decodeIfPresent<Int>("fruitVegPortionsPerDay"),
            caffeineDrinksPerDay = c.decodeIfPresent<Int>("caffeineDrinksPerDay"),
            latestCaffeine = c.decodeIfPresent<LifeLatestCaffeine>("latestCaffeine"),
        )

        override fun write(value: LifeHabits, c: KeyedEncodingContainer) {
            c.encodeOrNil(value.napRegularly, "napRegularly")
            c.encodeOrNil(value.snoringReported, "snoringReported")
            c.encodeOrNil(value.dietPattern, "dietPattern")
            c.encode(value.dietSpecifics, "dietSpecifics")
            c.encodeOrNil(value.lateMealsPerWeek, "lateMealsPerWeek")
            c.encodeOrNil(value.fruitVegPortionsPerDay, "fruitVegPortionsPerDay")
            c.encodeOrNil(value.caffeineDrinksPerDay, "caffeineDrinksPerDay")
            c.encodeOrNil(value.latestCaffeine, "latestCaffeine")
        }
    }
}

@Serializable(with = LifeHealthGoals.Serializer::class)
data class LifeHealthGoals(val goals: List<LifeHealthGoal> = emptyList()) {
    val isEmpty: Boolean get() = goals.isEmpty()

    companion object {
        val empty = LifeHealthGoals()
    }

    internal object Serializer : LifeAnswerSerializer<LifeHealthGoals>("LifeHealthGoals") {
        override fun answers(c: KeyedDecodingContainer) = LifeHealthGoals(goals = c.decode<List<LifeHealthGoal>>("goals"))
        override fun write(value: LifeHealthGoals, c: KeyedEncodingContainer) = c.encode(value.goals, "goals")
    }
}
// inlined: LifeSchemaKey, requireSchema: LifeAnswerSerializer
