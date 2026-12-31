package dev.healthlog.android.models

import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.swiftInt
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * A row of `GET /api/medications` as the server writes it. Every field a
 * server may not know yet is optional.
 *
 * `stockDosesRemaining` and `runwayDays`: null is "not tracked", 0 is "used up".
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class MedicationWireDTO(
    val id: String,
    val name: String,
    val dose: String,
    val treatmentClass: String? = null,
    val dosesPerUnit: Int? = null,
    /** Units of the stock one dose takes, a whole number or a fraction of a tablet. */
    val unitsPerDose: Double? = null,
    val category: String? = null,
    /** The name of a category of the person's own. */
    val categoryLabel: String? = null,
    val active: Boolean? = null,
    val notificationsEnabled: Boolean? = null,
    val remindersActive: Boolean? = null,
    val autoMarkTaken: Boolean? = null,
    val endedAt: WireDate? = null,
    val canEndCourse: Boolean? = null,
    val canStartCourse: Boolean? = null,
    val autoMarkTakenSince: WireDate? = null,
    /** Single reads only, like [ingredients]. */
    val related: RelatedLinks? = null,
    val ingredients: MedicationIngredients? = null,
    val hasIngredients: Boolean? = null,
    val courseCount: Int? = null,
    val previousCourseEndedOn: String? = null,
    /** Null means the account's lead. */
    val reorderLeadDays: Int? = null,
    /** The runway at which the medication is low on stock, resolved by the server. */
    val lowStockTriggerDays: Int? = null,
    /** The fewest doses the person wants to have at hand. */
    val minimumStockDoses: Int? = null,
    /** The server's own answer, never worked out here. */
    val belowMinimumStock: Boolean? = null,
    val schedules: List<MedicationScheduleDTO>? = null,
    val lastTakenAt: WireDate? = null,
    val todayEventCount: Int? = null,
    val stockDosesRemaining: Int? = null,
    val runwayDays: Int? = null,
    val oneShot: Boolean? = null,
    /** As needed: no schedule, nothing due, nothing counted, doses can be logged. */
    val asNeeded: Boolean? = null,
    /** False keeps the medication as a record: no due dose, no reminder, no figure. Absent is true. */
    val trackIntake: Boolean? = null,
    /** The stored schedule of a record. Information only. */
    val recordedSchedules: List<MedicationScheduleDTO>? = null,
    val courseStatus: MedicationCourseStatus? = null,
    val intakeActionable: Boolean? = null,
    /** `YYYY-MM-DD`, like [endsOn]. */
    val startsOn: String? = null,
    val endsOn: String? = null,
    /** `ORAL`, `INJECTION`, `TOPICAL` or `OTHER`. */
    val deliveryForm: String? = null,
    val pausedAt: WireDate? = null,
    val snoozedUntil: WireDate? = null,
    val createdAt: WireDate? = null,
    /** The server's next dose. Wins over the one computed here, and is never sent. */
    val nextDueAt: String? = null,
    /** How much the dose at [nextDueAt] is. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val nextDose: SlotDoseAnswer = SlotDoseAnswer.unsaid,
    /** [nextDueAt] is a dose that has passed and can still be taken. */
    val nextDueOverdue: Boolean? = null,
    val liveActivityEnabled: Boolean? = null,
    val criticalAlarmEnabled: Boolean? = null,
    val trackInjectionSites: Boolean? = null,
    /** Empty or absent allows all eight. */
    val allowedInjectionSites: List<String>? = null,
    /** What the server offers after all exclusions. Unlike the list above, empty means nothing; null is an older server. */
    val offeredInjectionSites: List<String>? = null,
    /** `APPLE_HEALTH` for a medication mirrored from an iPhone. */
    val externalSource: String? = null,
    val externalId: String? = null,
    /** The person's own directions. Shown, never sent. */
    val note: String? = null,
) {
    companion object
}

/** The medication as the app uses it, built from a [MedicationWireDTO]. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Medication(
    val id: String,
    val name: String,
    val dose: String,
    val treatmentClass: String? = null,
    val category: String? = null,
    val dosesPerUnit: Int? = null,
    /** Null counts as one, see [effectiveUnitsPerDose]. */
    val unitsPerDose: Double? = null,
    val schedule: MedicationSchedule,
    val lastTakenAt: WireDate? = null,
    val todayEventCount: Int? = null,
    val notificationsEnabled: Boolean = true,
    val active: Boolean = true,
    /** Stamped here when the person archives; the server has no such field. */
    val archivedAt: WireDate? = null,
    /** A day as midnight UTC, like [endsOn]. */
    val startsOn: WireDate? = null,
    val endsOn: WireDate? = null,
    val oneShot: Boolean = false,
    val asNeeded: Boolean = false,
    /** As the server sent it. Read [tracksIntake]. */
    val trackIntake: Boolean? = null,
    val recordedSchedule: MedicationSchedule? = null,
    val deliveryForm: String? = null,
    val createdAt: WireDate? = null,
    val nextDueAt: WireDate? = null,
    /** Of that dose alone: who names another one takes it away. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val nextDose: SlotDoseAnswer = SlotDoseAnswer.unsaid,
    val nextDueOverdue: Boolean? = null,
    val liveActivityEnabled: Boolean? = null,
    val criticalAlarmEnabled: Boolean? = null,
    val trackInjectionSites: Boolean = false,
    val allowedInjectionSites: List<InjectionSite> = emptyList(),
    /** The server's own answer. When it is there, nothing else decides. Read through the function of the same name. */
    val offeredInjectionSites: List<InjectionSite>? = null,
    val externalSource: String? = null,
    val externalId: String? = null,
    val pausedAt: WireDate? = null,
    val stockDosesRemaining: Int? = null,
    val runwayDays: Int? = null,
    /** As the server sent it. Read [isIntakeActionable]. */
    val courseStatus: MedicationCourseStatus? = null,
    val intakeActionable: Boolean? = null,
    // The fields Swift keeps as `var` beside its initialiser.
    val categoryLabel: String? = null,
    val remindersActive: Boolean? = null,
    val endedAt: WireDate? = null,
    val canEndCourse: Boolean? = null,
    val canStartCourse: Boolean? = null,
    val autoMarkTakenSince: WireDate? = null,
    val related: RelatedLinks? = null,
    val ingredients: MedicationIngredients? = null,
    val hasIngredients: Boolean? = null,
    val autoMarkTaken: Boolean? = null,
    val courseCount: Int? = null,
    val previousCourseEndedOn: String? = null,
    val reorderLeadDays: Int? = null,
    val lowStockTriggerDays: Int? = null,
    val minimumStockDoses: Int? = null,
    val belowMinimumStock: Boolean? = null,
    val note: String? = null,
) {
    /** A GLP-1 is an injection even when the server does not name the form. */
    val isInjection: Boolean
        get() = deliveryForm?.uppercase() == "INJECTION" || treatmentClass?.uppercase() == "GLP1"

    /**
     * A dose in applications: nobody weighs a cream, so it takes nothing from the
     * supply and a pack is there or used up. The rule of the server.
     */
    val isUnmeasured: Boolean
        get() = unmeasuredDose.matches(dose)

    /** The flag alone is not enough: without a time nothing is claimed. */
    val hasOpenOverdueDose: Boolean
        get() = (nextDueOverdue ?: false) && nextDueAt != null

    /** Whether a dose taken asks for the place of the injection. */
    val injectionSiteCaptureEnabled: Boolean
        get() {
            offeredInjectionSites?.let { return it.isNotEmpty() }
            if (!isInjection) return false
            return treatmentClass?.uppercase() == "GLP1" || trackInjectionSites
        }

    /** What the picker offers: the server's answer, or worked out here for an older one. */
    fun offeredInjectionSites(globalExcluded: List<InjectionSite>): List<InjectionSite> =
        offeredInjectionSites ?: InjectionSiteEffectiveSet.effective(allowed = allowedInjectionSites, globalExcluded = globalExcluded)

    val effectiveUnitsPerDose: Double
        get() = unitsPerDose?.takeIf { it > 0 } ?: 1.0

    companion object
}

/** A time on the clock, kept within the day. */
@ConsistentCopyVisibility
@Serializable
data class TimeOfDay private constructor(val hour: Int, val minute: Int) : Comparable<TimeOfDay> {
    override fun compareTo(other: TimeOfDay): Int = compareValuesBy(this, other, TimeOfDay::hour, TimeOfDay::minute)

    companion object {
        // In here the name means the constructor, everywhere else this function.
        operator fun invoke(hour: Int, minute: Int): TimeOfDay = TimeOfDay(hour.coerceIn(0, 23), minute.coerceIn(0, 59))

        /** The server's `HH:mm`, null for anything else. */
        fun parse(raw: String): TimeOfDay? {
            val parts = raw.splitOmittingEmpty(':')
            if (parts.size != 2) return null
            val hour = parts[0].swiftInt() ?: return null
            val minute = parts[1].swiftInt() ?: return null
            if (hour !in 0..23 || minute !in 0..59) return null
            return TimeOfDay(hour = hour, minute = minute)
        }
    }
}

/** Sunday is 0, as in the server's `daysOfWeek`. */
@Serializable(with = Weekday.Serializer::class)
enum class Weekday(val rawValue: Int) {
    sun(0),
    mon(1),
    tue(2),
    wed(3),
    thu(4),
    fri(5),
    sat(6),
    ;

    /** The number, as Swift writes it. */
    internal object Serializer : KSerializer<Weekday> {
        override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.Weekday", PrimitiveKind.INT)
        override fun deserialize(decoder: Decoder): Weekday = decoder.decodeInt().let {
            fromRawValue(it) ?: throw SerializationException("No weekday $it")
        }

        override fun serialize(encoder: Encoder, value: Weekday) = encoder.encodeInt(value.rawValue)
    }

    companion object {
        fun fromRawValue(rawValue: Int): Weekday? = entries.firstOrNull { it.rawValue == rawValue }
    }
}

private val unmeasuredDose = Regex("""\s*(\d+([.,]\d+)?)?\s*applications\s*""", RegexOption.IGNORE_CASE)
