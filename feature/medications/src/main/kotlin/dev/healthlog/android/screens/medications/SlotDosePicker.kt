package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MedicationUnitsPerDose
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.serverTakesHalves

/**
 * The units of one dose time. The picker writes the raw choice: "Standard"
 * clears it, so the time takes the dose of the medication. The line under it is
 * the server's own figure, shown only while the time stands on "Standard", and
 * withheld as soon as something it depends on has moved in this form: a stale
 * figure under a changed picker would read as a confirmation.
 */
@Composable
fun SlotDosePicker(
    /** The dose time this row edits, `HH:mm`, the key of both maps. */
    timeKey: String,
    /** The place of the row, for its identifier only. */
    index: Int,
    intents: SlotDoseIntents,
    onIntents: (SlotDoseIntents) -> Unit,
    /** The raw choices the server sent. A time missing here inherits. */
    baseline: Map<String, Double>,
    /** What the server says each time takes, read as it is. */
    serverEffective: Map<String, Double>,
    /** True once the dose of the medication moved in this form. */
    medicationDoseChanged: Boolean,
) {
    val current = SlotDosePicker.current(intents[timeKey], baseline[timeKey])
    val inherit = localizedString("med.schedule.slotDose.inherit")
    HLFormPicker(
        localizedString("med.schedule.slotDose.label"),
        current,
        onSelect = { choice ->
            onIntents(
                intents + (
                    timeKey to when (choice) {
                        is SlotDoseSelection.Inherit -> RecordPatchField.Clear
                        is SlotDoseSelection.Override -> RecordPatchField.Set(choice.units.decimalValue)
                    }
                    ),
            )
        },
        options = SlotDosePicker.options(current),
        modifier = Modifier.testTag("med.schedule.slotDose.$index"),
    ) { option ->
        when (option) {
            is SlotDoseSelection.Inherit -> inherit
            is SlotDoseSelection.Override -> option.units.label
        }
    }
    val effective = serverEffective[timeKey]
    val isLocallyEdited = intents[timeKey] != null || medicationDoseChanged
    if (effective != null && !isLocallyEdited && current == SlotDoseSelection.Inherit) {
        Text(localizedString("med.schedule.slotDose.effective %@", MedicationUnitsPerDose.from(decimal = effective).label), HLTextRole.footnote)
    }
}

object SlotDosePicker {
    /** What the picker shows right now. */
    fun current(intent: RecordPatchField<Double>?, raw: Double?): SlotDoseSelection {
        val value = when (intent) {
            is RecordPatchField.Clear -> null
            is RecordPatchField.Set -> intent.newValue
            is RecordPatchField.Unchanged, null -> raw
        }
        return if (value == null) SlotDoseSelection.Inherit else SlotDoseSelection.Override(MedicationUnitsPerDose.from(decimal = value))
    }

    /** The listed units, and this time's own where it is a valid value outside the list (15, set on the web). */
    fun options(current: SlotDoseSelection): List<SlotDoseSelection> {
        val listed = MedicationUnitsPerDose.pickerOptions(offeringHalves = MedicationUnitsPerDose.serverTakesHalves()).map { SlotDoseSelection.Override(it) }
        return (listOf(SlotDoseSelection.Inherit) + listed + current).distinct()
    }
}
// inlined: HLRowTitle: the picker of the design system draws the title of its row
