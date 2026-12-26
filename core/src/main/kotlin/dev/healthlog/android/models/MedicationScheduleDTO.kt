package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.swiftInt
import kotlinx.serialization.Serializable

/** One schedule row, both as the server sends it and as a `schedules` replace writes it. */
@Serializable(with = MedicationScheduleDTO.Serializer::class)
data class MedicationScheduleDTO(
    /** `HH:mm`. */
    val windowStart: String,
    val windowEnd: String? = null,
    val label: String? = null,
    val dose: String? = null,
    /** The person's own choice for this slot. Null means "as the medication", which is a choice too. */
    val unitsPerDose: Double? = null,
    /** What the server resolved from it. Read only, [Serializer] never writes it. */
    val resolvedUnitsPerDose: Double? = null,
    /** `"1,2,3"` or, every second week, `"i2;1,2,3"`. Sunday is 0. */
    val daysOfWeek: String? = null,
    /** Up to eight `HH:mm`. Without any, [windowStart] is the time. */
    val timesOfDay: List<String>? = null,
    /** Excludes [rollingIntervalDays]. */
    val rrule: String? = null,
    /** Days after the last dose taken. */
    val rollingIntervalDays: Int? = null,
    /** Without it the span of the window counts, where the row has a single time. */
    val reminderGraceMinutes: Int? = null,
    /**
     * Weeks on. The phase counts from the medication's start day; there is no
     * anchor on the row, and the server knows none.
     */
    val cyclicOnWeeks: Int? = null,
    val cyclicOffWeeks: Int? = null,
    /** Has to go out for a cyclic row: without it the server ignores the two week counts. */
    val scheduleType: ScheduleType? = null,
    /** A replace that leaves these out resets the person's windows. */
    val doseWindows: List<MedicationDoseWindowDTO>? = null,
) {
    internal object Serializer : HandWrittenCodable<MedicationScheduleDTO>("MedicationScheduleDTO") {
        override fun init(c: KeyedDecodingContainer) = MedicationScheduleDTO(
            windowStart = c.decode<String>("windowStart"),
            windowEnd = c.decodeIfPresent<String>("windowEnd"),
            label = c.decodeIfPresent<String>("label"),
            dose = c.decodeIfPresent<String>("dose"),
            unitsPerDose = c.decodeIfPresent<Double>("unitsPerDose"),
            resolvedUnitsPerDose = c.decodeIfPresent<Double>("resolvedUnitsPerDose"),
            daysOfWeek = c.decodeIfPresent<String>("daysOfWeek"),
            timesOfDay = c.decodeIfPresent<List<String>>("timesOfDay"),
            rrule = c.decodeIfPresent<String>("rrule"),
            rollingIntervalDays = c.decodeIfPresent<Int>("rollingIntervalDays"),
            reminderGraceMinutes = c.decodeIfPresent<Int>("reminderGraceMinutes"),
            cyclicOnWeeks = c.decodeIfPresent<Int>("cyclicOnWeeks"),
            cyclicOffWeeks = c.decodeIfPresent<Int>("cyclicOffWeeks"),
            scheduleType = c.decodeIfPresent<ScheduleType>("scheduleType"),
            doseWindows = c.decodeIfPresent<List<MedicationDoseWindowDTO>>("doseWindows"),
        )

        override fun encode(value: MedicationScheduleDTO, c: KeyedEncodingContainer) {
            c.encode(value.windowStart, "windowStart")
            c.encodeIfPresent(value.windowEnd, "windowEnd")
            c.encodeIfPresent(value.label, "label")
            c.encodeIfPresent(value.dose, "dose")
            c.encodeIfPresent(value.unitsPerDose, "unitsPerDose")
            // resolvedUnitsPerDose stays out: sent back it would turn "as the
            // medication" into a choice nobody made.
            c.encodeIfPresent(value.daysOfWeek, "daysOfWeek")
            c.encodeIfPresent(value.timesOfDay, "timesOfDay")
            c.encodeIfPresent(value.rrule, "rrule")
            c.encodeIfPresent(value.rollingIntervalDays, "rollingIntervalDays")
            c.encodeIfPresent(value.reminderGraceMinutes, "reminderGraceMinutes")
            c.encodeIfPresent(value.cyclicOnWeeks, "cyclicOnWeeks")
            c.encodeIfPresent(value.cyclicOffWeeks, "cyclicOffWeeks")
            // This also writes the cache, so the unknown tag goes missing instead of failing the write.
            c.encodeIfPresent(value.scheduleType.takeIf { it != ScheduleType.unknown }, "scheduleType")
            c.encodeIfPresent(value.doseWindows, "doseWindows")
        }
    }
}

/** When a dose counts as on time. Outside of it the late tail of the cadence applies. */
@Serializable
data class MedicationDoseWindowDTO(
    /** The dose time the window belongs to. */
    val timeOfDay: String,
    val start: String,
    val end: String,
)

/** Reads the server's text for weekdays and interval. What it does not know is "every day, every week". */
object MedicationScheduleRecurrence {
    data class Parsed(val daysOfWeek: List<Int>, val intervalWeeks: Int)

    fun parse(value: String?): Parsed {
        val raw = value
        if (raw.isNullOrEmpty()) return Parsed(daysOfWeek = emptyList(), intervalWeeks = 1)
        parseEncoded(raw)?.let { return it }
        val days = normalizeDays(raw.splitOmittingEmpty(',').mapNotNull { it.swiftInt() })
        return Parsed(daysOfWeek = days, intervalWeeks = 1)
    }

    private fun parseEncoded(raw: String): Parsed? {
        val semicolonIndex = raw.indexOf(';')
        if (!raw.startsWith("i") || semicolonIndex < 0) return null
        val interval = raw.substring(1, semicolonIndex).swiftInt()
        if (interval == null || interval !in 1..4) return null
        val daysSubstring = raw.substring(semicolonIndex + 1)
        val days = normalizeDays(daysSubstring.splitOmittingEmpty(',').mapNotNull { it.swiftInt() })
        return Parsed(daysOfWeek = days, intervalWeeks = interval)
    }

    private fun normalizeDays(days: List<Int>): List<Int> = days.filter { it in 0..6 }.toSet().sorted()
}
