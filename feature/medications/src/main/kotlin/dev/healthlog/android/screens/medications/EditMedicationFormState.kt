package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationAutoMarkTakenFormValue
import dev.healthlog.android.models.MedicationUnitsPerDose
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.models.displaySchedule
import dev.healthlog.android.models.replacingSchedule
import dev.healthlog.android.models.serverKnowsTrackIntake
import dev.healthlog.android.models.tracksIntake
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.fromRawValue
import java.time.Instant

/** What the editor of a medication is filled with, read from the medication and nothing else. */
data class EditMedicationFormState(
    val name: String,
    val dose: String,
    /** The person's own note, "" for none. */
    val note: String,
    val times: List<TimeOfDay>,
    /** Null when the stored category is one this app has no row for. It opens as itself, and an untouched save never names it. */
    val category: MedicationCategoryOption?,
    /** The word of the picker row for such a category. */
    val unknownCategoryLabel: String?,
    val treatmentClass: MedicationTreatmentClassOption,
    val dosesPerUnitText: String,
    val unitsPerDose: MedicationUnitsPerDose,
    /** The raw choices by `HH:mm`. A slot the server left null is absent: made explicit, it would become a choice nobody made. */
    val slotUnitsPerDose: Map<String, Double>,
    /** What the server says each slot takes. Shown, never written. */
    val serverEffectiveUnitsPerDose: Map<String, Double>,
    val notificationsEnabled: Boolean,
    val deliveryForm: MedicationDeliveryFormOption,
    val trackInjectionSites: Boolean,
    val allowedInjectionSites: Set<InjectionSite>,
    val cadenceKind: CadenceKind,
    val cadenceSub: CadenceSubControls,
    val startsOn: Instant?,
    val endsOn: Instant?,
    val isOneShot: Boolean,
    val graceMinutes: Int?,
    val trackIntake: Boolean,
    /** Null when the server does not know the field; then the switch is neither offered nor sent. */
    val serverTrackIntake: Boolean?,
    /** "Record doses automatically", as served. */
    val autoMarkTaken: MedicationAutoMarkTakenFormValue,
) {
    /** The times the editor opens with: what the rules of the picker leave of them. */
    val editorTimes: List<TimeOfDay>
        get() = constrainedTimes(times, kind = cadenceKind)

    /** As needed has no reminder to be late for, so a stored grace reads as off. */
    val editorGraceEnabled: Boolean
        get() = graceMinutes != null && cadenceKind != CadenceKind.asNeeded

    companion object {
        /** `init(from:)` */
        fun from(served: Medication, now: Instant = HLClock.now()): EditMedicationFormState {
            // A medication kept as a record has no live schedule; the form opens
            // on the stored one, or a save would write a plan nobody chose.
            val medication = served.replacingSchedule(served.displaySchedule)
            // The times of every row, not of the first: a write replaces them all.
            val unionTimes = medication.schedule.times.distinct().sorted()
            val stored = medication.category
            // An unknown category is not "Other": mapped there, every save stored OTHER.
            val category = if (stored == null) MedicationCategoryOption.other else MedicationCategoryOption.entries.fromRawValue(stored)
            val inferred = MedicationCadenceLogic.infer(medication, now = now)
            return EditMedicationFormState(
                name = medication.name,
                dose = medication.dose,
                note = served.note.orEmpty(),
                times = unionTimes.ifEmpty { listOf(TimeOfDay(hour = 8, minute = 0)) },
                category = category,
                unknownCategoryLabel = if (stored != null && category == null) MedicationCard.localizedCategory(stored, label = medication.categoryLabel) else null,
                treatmentClass = medication.treatmentClass?.let { MedicationTreatmentClassOption.entries.fromRawValue(it) } ?: MedicationTreatmentClassOption.generic,
                dosesPerUnitText = medication.dosesPerUnit?.toString().orEmpty(),
                unitsPerDose = MedicationUnitsPerDose.from(decimal = medication.unitsPerDose ?: 1.0),
                slotUnitsPerDose = MedicationCadenceLogic.rawSlotUnitsPerDose(medication.schedule.entries),
                serverEffectiveUnitsPerDose = MedicationCadenceLogic.serverEffectiveUnitsPerDose(medication.schedule.entries),
                notificationsEnabled = medication.notificationsEnabled,
                deliveryForm = MedicationDeliveryFormOption.from(wire = medication.deliveryForm),
                trackInjectionSites = medication.trackInjectionSites,
                allowedInjectionSites = medication.allowedInjectionSites.toSet(),
                cadenceKind = inferred.kind,
                cadenceSub = inferred.sub,
                startsOn = medication.startsOn,
                endsOn = medication.endsOn,
                isOneShot = medication.oneShot,
                graceMinutes = medication.schedule.entries.firstOrNull()?.reminderGraceMinutes,
                trackIntake = served.tracksIntake,
                serverTrackIntake = served.trackIntake,
                autoMarkTaken = MedicationAutoMarkTakenFormValue(served),
            )
        }

        /** As many times as the picker of a rhythm keeps: none as needed, one for a rolling one. */
        fun constrainedTimes(times: List<TimeOfDay>, kind: CadenceKind): List<TimeOfDay> =
            times.take(maxOf(MedicationCadenceLogic.maxTimes(kind), 0))
    }
}

// inlined: uniqueSorted: distinct().sorted()

/**
 * Which `trackIntake` a write names. The server leaves the field alone when it
 * is missing, and ignores the plan of a record unless it is named. So it is
 * named when the person moved the switch, or edited the plan of a record, and
 * never to a server that does not know it ([server] null).
 */
object MedicationTrackIntakeWrite {
    fun value(server: Boolean?, edited: Boolean, scheduleChanged: Boolean): Boolean? = when {
        server == null -> null
        edited != server -> edited
        !server && scheduleChanged -> false
        else -> null
    }

    fun value(form: MedicationTrackIntakeFormValue, scheduleChanged: Boolean): Boolean? =
        value(server = form.server, edited = form.tracked, scheduleChanged = scheduleChanged)

    /** A new medication starts tracked, so only a switch turned off is sent. */
    fun create(switchOn: Boolean, served: List<Medication>): Boolean? =
        if (!Medication.serverKnowsTrackIntake(served)) null else value(server = true, edited = switchOn, scheduleChanged = false)
}

/** Where the keyboard of the form belongs. Every decision that moves the focus is made here, the sheet keeps where it is. */
object MedicationEditorFocus {
    /** Upper case, because every Kotlin enum already has a `name`. */
    enum class Field { Name, Dose }

    sealed interface Event {
        /** The sheet stands. */
        data object SheetSettled : Event

        /** The key of the keyboard that ends a field. */
        data class Submitted(val field: Field) : Event

        /** The picker, one of its rows or the times were touched. A keyboard over the control being used is a dead end. */
        data object ScheduleEditorEngaged : Event
    }

    @Suppress("UNUSED_PARAMETER") // As in Swift: no decision depends on where the focus is, and the callers say it.
    fun resolve(event: Event, from: Field?): Field? = when (event) {
        is Event.SheetSettled -> Field.Name
        is Event.Submitted -> if (event.field == Field.Name) Field.Dose else null
        is Event.ScheduleEditorEngaged -> null
    }
}

/** What a dose time takes: as the medication does, or a number of its own. "As the medication" is no number but the absence of one. */
sealed interface SlotDoseSelection {
    data object Inherit : SlotDoseSelection

    data class Override(val units: MedicationUnitsPerDose) : SlotDoseSelection
}
