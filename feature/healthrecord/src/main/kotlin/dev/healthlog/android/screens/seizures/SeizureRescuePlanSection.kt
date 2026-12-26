package dev.healthlog.android.screens.seizures

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.entryText
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.seizures.SeizureRescueRoute
import dev.healthlog.android.models.seizures.SeizureTypeDTO
import dev.healthlog.android.models.seizures.SeizureTypeWrite
import dev.healthlog.android.models.shownDose
import dev.healthlog.android.models.tracksIntake
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.trimmingWhitespaces
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/**
 * The emergency plan of a seizure type and its rescue medication. The plan is
 * the person's own agreement with the care team: the app keeps it and suggests
 * nothing. The medication is one of the record's as-needed medications, because
 * the server accepts no other; amount, unit and route follow once one is chosen.
 */
@Composable
fun SeizureRescuePlanSection(draft: SeizureRescuePlanDraft, onChange: (SeizureRescuePlanDraft) -> Unit, editing: SeizureTypeDTO?, medications: MedicationsStore) {
    // The list may not be loaded yet, as in About me.
    LaunchedEffect(Unit) { if (medications.medications.isEmpty()) medications.load() }
    val options = SeizureRescuePlanDraft.options(medications.medications, editing)
    Section(
        header = { HLSectionHeader(localizedString("seizures.types.plan")) },
        footer = { Text(localizedString("seizures.types.planHint")) },
    ) {
        TextField(
            localizedString("seizures.types.plan"), draft.plan, { onChange(draft.copy(plan = it.prefixCharacters(SeizureRescuePlanDraft.planMax))) },
            Modifier.testTag("seizures.types.plan"), growsVertically = true, minLines = 3, maxLines = 10,
        )
    }
    Section(
        header = { HLSectionHeader(localizedString("seizures.rescue.title")) },
        footer = if (options.isEmpty()) { { Text(localizedString("seizures.types.noAsNeeded")) } } else null,
    ) {
        HLFormPicker(
            localizedString("seizures.rescue.medication"), draft.medicationId, { onChange(draft.copy(medicationId = it)) }, listOf(null) + options.map { it.id },
            Modifier.testTag("seizures.types.rescueMedication"),
        ) { id -> options.firstOrNull { it.id == id }?.title ?: localizedString("seizures.types.noMedication") }
        if (draft.medicationId != null) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically) {
                TextField(
                    localizedString("seizures.rescue.dose"), draft.amount, { onChange(draft.copy(amount = it)) }, Modifier.weight(1f).testTag("seizures.types.rescueDose"),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                TextField(localizedString("seizures.rescue.unit"), draft.unit, { onChange(draft.copy(unit = it.prefixCharacters(SeizureRescuePlanDraft.unitMax))) }, Modifier.weight(1f))
            }
            WordOrNonePicker(localizedString("seizures.rescue.route"), draft.route, { onChange(draft.copy(route = it)) }, SeizureRescueRoute.choices)
        }
    }
}

/** The state of the plan fields and what a save sends of them. */
data class SeizureRescuePlanDraft(val plan: String, val medicationId: String?, val amount: String, val unit: String, val route: SeizureRescueRoute?) {
    data class MedicationOption(val id: String, val title: String)

    private val trimmedPlan: String get() = plan.trimmingWhitespacesAndNewlines()
    private val trimmedAmount: String get() = amount.trimmingWhitespaces()
    private val trimmedUnit: String get() = unit.trimmingWhitespaces()

    /** An amount is a number the server takes, or left out. */
    val isValid: Boolean
        get() {
            if (medicationId == null || trimmedAmount.isEmpty()) return true
            val value = LocaleDecimalParser.parse(trimmedAmount) ?: return false
            return value > 0 && value <= amountMax
        }

    /**
     * [to] with what differs from the stored type. An untouched field stays
     * out, so a plan the server could not read is not cleared. Without a
     * medication there is no dose: taking it out clears the dose.
     */
    fun apply(to: SeizureTypeWrite, from: SeizureTypeDTO?): SeizureTypeWrite {
        val stored = of(from)
        val withPlan = to.copy(
            rescuePlan = if (trimmedPlan == stored.trimmedPlan) to.rescuePlan else field(trimmedPlan.ifEmpty { null }),
            rescueMedicationId = if (medicationId == stored.medicationId) to.rescueMedicationId else field(medicationId),
        )
        if (medicationId == null) {
            if (stored.medicationId == null) return withPlan
            return withPlan.copy(
                rescueDoseAmount = if (stored.amount.isEmpty()) to.rescueDoseAmount else RecordPatchField.Clear,
                rescueDoseUnit = if (stored.unit.isEmpty()) to.rescueDoseUnit else RecordPatchField.Clear,
                rescueRoute = if (from?.rescueRoute == null) to.rescueRoute else RecordPatchField.Clear,
            )
        }
        // Compared as typed: the shown text of an untouched dose is no edit.
        return withPlan.copy(
            rescueDoseAmount = if (trimmedAmount == stored.trimmedAmount) to.rescueDoseAmount else field(LocaleDecimalParser.parse(trimmedAmount)),
            rescueDoseUnit = if (trimmedUnit == stored.trimmedUnit) to.rescueDoseUnit else field(trimmedUnit.ifEmpty { null }),
            rescueRoute = if (route == stored.route) to.rescueRoute else field(route),
        )
    }

    private fun <Value : Any> field(value: Value?): RecordPatchField<Value> = if (value == null) RecordPatchField.Clear else RecordPatchField.Set(value)

    companion object {
        // What the server takes at most.
        const val planMax = 2000
        const val unitMax = 20
        const val amountMax = 100_000.0

        /** Every stored digit: a rounded dose would be a wrong dose. */
        fun of(type: SeizureTypeDTO?) = SeizureRescuePlanDraft(
            plan = type?.plan.orEmpty(),
            medicationId = type?.rescueMedicationId,
            amount = RecordedNumber.entryText(type?.rescueDoseAmount),
            unit = type?.rescueDoseUnit.orEmpty(),
            route = type?.rescueRoute?.takeIf { it != SeizureRescueRoute.unrecognized },
        )

        /** The as-needed medications whose intake is tracked, which is what the server accepts, and the one the type names today even when it no longer is one of them. */
        fun options(medications: List<Medication>, editing: SeizureTypeDTO?): List<MedicationOption> {
            val options = medications.filter { it.asNeeded && it.tracksIntake }
                .map { MedicationOption(it.id, if (it.dose.isEmpty()) it.name else "${it.name} (${it.shownDose})") }
            val id = editing?.rescueMedicationId?.takeIf { named -> options.none { it.id == named } } ?: return options
            return options + MedicationOption(id, editing.rescueMedicationName ?: medications.firstOrNull { it.id == id }?.name ?: id)
        }
    }
}

// inlined: HLRowTitle: HLFormPicker
// inlined: seizures_notrecorded: WordOrNonePicker
