package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.serverKnowsTrackIntake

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

// omitted: EditMedicationFormState, note, times, category, unknownCategoryLabel, treatmentClass, dosesPerUnitText: the values of an existing medication, come with its editor
// omitted: unitsPerDose, slotUnitsPerDose, serverEffectiveUnitsPerDose, notificationsEnabled, deliveryForm, trackInjectionSites: see above
// omitted: allowedInjectionSites, cadenceKind, cadenceSub, startsOn, endsOn, isOneShot, graceMinutes, trackIntake: see above
// omitted: serverTrackIntake, autoMarkTaken, editorTimes, constrainedTimes, editorGraceEnabled: see above
// omitted: SlotDoseSelection, inherit, override: the dose of a single time is set in the editor only
