package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLClosingAction
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLNumberField
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLUnit
import dev.healthlog.android.designsystem.HlClosingAction
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Label
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.InventorySanity
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationContainerType
import dev.healthlog.android.models.MedicationInventoryCreate
import dev.healthlog.android.models.MedicationInventoryItemDTO
import dev.healthlog.android.models.MedicationInventoryPatch
import dev.healthlog.android.models.medicationInventoryUnitsCap
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.serverCases
import dev.healthlog.android.models.shownDose
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import java.time.Instant
import kotlinx.coroutines.CancellationException

object MedicationSupplyEditorSheet {
    /** `SupplyEditorTarget` of the page: a new container, or the one tapped. */
    data class Target(val item: MedicationInventoryItemDTO? = null)

    /**
     * What the container comes in once it is registered. No write can change it,
     * so it is stated and not offered. Null for a new one, where it is chosen.
     */
    fun fixedType(editing: MedicationInventoryItemDTO?): MedicationContainerType? = editing?.let { it.containerType ?: MedicationContainerType.other }

    /** A new container holds at least one unit, a correction may reach zero. */
    fun unitsRange(isEditing: Boolean): ClosedFloatingPointRange<Double> = (if (isEditing) 0.0 else 1.0)..medicationInventoryUnitsCap.toDouble()

    /** A pack nobody can count needs no number. */
    fun canSave(units: Double?, isCounted: Boolean = true): Boolean = units != null || !isCounted

    /** Null when the write landed or waits for the connection; else the server's refusal, which stands in the sheet. */
    suspend fun writeOutcome(write: suspend () -> Unit): HLError? = try {
        write()
        null
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: HLError) {
        error.takeUnless { it.shouldPersistToOutbox }
    } catch (error: Exception) {
        HLError.Unknown(error.toString())
    }

    /**
     * A correction names only what changed: the count written back with every
     * save would undo a dose booked since the sheet opened. Null when nothing
     * changed at all.
     */
    fun correctionPatch(
        units: Double?,
        initialUnits: Double?,
        hasExpiry: Boolean,
        expiry: Instant,
        initialHasExpiry: Boolean,
        initialExpiry: Instant,
    ): MedicationInventoryPatch? {
        val expiryField: RecordPatchField<Instant> = when {
            hasExpiry -> if (!initialHasExpiry || expiry != initialExpiry) RecordPatchField.Set(expiry) else RecordPatchField.Unchanged
            initialHasExpiry -> RecordPatchField.Clear
            else -> RecordPatchField.Unchanged
        }
        val unitsField = units?.takeIf { it != initialUnits }
        if (expiryField is RecordPatchField.Unchanged && unitsField == null) return null
        return MedicationInventoryPatch(printedExpiry = expiryField, unitsRemaining = unitsField)
    }
}

/** The `@State` of the sheet, seeded from the container it corrects. */
private class SupplyEditorState(val item: MedicationInventoryItemDTO?, val isCounted: Boolean) {
    private val initialType = item?.containerType ?: MedicationContainerType.other
    private val initialUnits = item?.unitsRemaining?.let(InventorySanity::validUnits)
    private val initialHasExpiry = item?.printedExpiry != null
    private val initialExpiry = item?.printedExpiry ?: HLClock.now()

    var containerType by mutableStateOf(initialType)

    /** Null while the field holds nothing usable. */
    var units: Double? by mutableStateOf(initialUnits)
    var hasExpiry by mutableStateOf(initialHasExpiry)
    var expiry: Instant by mutableStateOf(initialExpiry)
    var isBusy by mutableStateOf(false)
        private set

    /** The refusal of the last write; the sheet stays open with it. */
    var writeError: HLError? by mutableStateOf(null)
        private set
    var writeErrorTick by mutableIntStateOf(0)
        private set
    val closing = HLClosingAction()

    val isEditing: Boolean get() = item != null

    val isDirty: Boolean
        get() = containerType != initialType || units != initialUnits || hasExpiry != initialHasExpiry || (hasExpiry && expiry != initialExpiry)

    /** Runs one write with the sheet busy. True when the sheet may close. */
    suspend fun run(write: suspend () -> HLError?): Boolean {
        isBusy = true
        try {
            writeError = write()
            if (writeError != null) writeErrorTick += 1
            return writeError == null
        } finally {
            isBusy = false
        }
    }

    suspend fun commit(onRegister: suspend (MedicationInventoryCreate) -> HLError?, onUpdate: suspend (MedicationInventoryPatch) -> HLError?): Boolean {
        if (!MedicationSupplyEditorSheet.canSave(units, isCounted)) return false
        val units = units.takeIf { isCounted }
        if (!isEditing) {
            return run { onRegister(MedicationInventoryCreate(unitsTotal = units, containerType = containerType, printedExpiry = expiry.takeIf { hasExpiry })) }
        }
        val patch = MedicationSupplyEditorSheet.correctionPatch(units, initialUnits, hasExpiry, expiry, initialHasExpiry, initialExpiry) ?: return true
        return run { onUpdate(patch) }
    }
}

/**
 * One container of a supply: registered with its form, its units and its printed
 * date, or corrected, opened, used up and deleted. It counts units, not doses;
 * what follows from a write (states, dates, the stock) the server says.
 *
 * Each intent answers the refusal, or null when the write went out or waits.
 */
@Composable
fun MedicationSupplyEditorSheet(
    medication: Medication,
    /** Null registers a new container. */
    item: MedicationInventoryItemDTO?,
    onRegister: suspend (MedicationInventoryCreate) -> HLError?,
    onUpdate: suspend (MedicationInventoryPatch) -> HLError?,
    onDelete: suspend () -> HLError?,
) {
    val state = remember { SupplyEditorState(item, isCounted = !medication.isUnmeasured) }
    val haptics = LocalHapticFeedback.current
    val canSave = MedicationSupplyEditorSheet.canSave(state.units, state.isCounted) && !state.isBusy
    HLSheetScaffold(
        localizedString(if (state.isEditing) "med.inventory.editor.title.edit" else "med.inventory.editor.title.add"),
        size = HLSheetSize.Standard,
        action = if (state.isEditing) {
            HLSheetAction.save(isEnabled = canSave) { state.commit(onRegister, onUpdate) }
        } else {
            HLSheetAction.add(isEnabled = canSave) { state.commit(onRegister, onUpdate) }
        },
        isDirty = state.isDirty,
    ) {
        HlDeleteConfirmation {
            HLPage {
                SummaryCard(medication)
                state.writeError?.let { HLFormErrorText(it.userFacingDescription, Modifier.testTag("med.inventory.editor.error")) }
                TypeCard(state)
                if (state.isCounted) {
                    HLCard {
                        HLNumberField(
                            localizedString(if (state.isEditing) "med.inventory.editor.units.remaining.label" else "med.inventory.editor.units.total.label"),
                            state.units,
                            { state.units = it },
                            HLUnit.Plain,
                            Modifier.testTag("med.inventory.editor.units"),
                            range = MedicationSupplyEditorSheet.unitsRange(state.isEditing),
                            fractionDigits = 0..2,
                        )
                    }
                }
                ExpiryCard(state)
                if (state.isEditing) {
                    LifecycleCard(state, onUpdate)
                    HLDeleteButton(
                        HLDeleteButton.Form.page,
                        HLDeleteAction.confirmed(title = localizedString("med.inventory.editor.delete.confirm.title")) { state.run(onDelete) },
                        Modifier.testTag("med.inventory.editor.delete"),
                        title = localizedString("med.inventory.editor.delete.cta"),
                        enabled = !state.isBusy,
                    )
                }
            }
        }
        HlClosingAction(state.closing)
        OnChange(state.writeErrorTick) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Reject) }
    }
}

@Composable
private fun SummaryCard(medication: Medication) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
    Image("shippingbox", font = HLTextRole.footnote.font, foregroundStyle = HLTextRole.footnote.color)
    Text(if (medication.dose.isEmpty()) medication.name else "${medication.name}, ${medication.shownDose}", HLTextRole.factLabel)
}

@Composable
private fun TypeCard(state: SupplyEditorState) = HLCard {
    val fixedType = MedicationSupplyEditorSheet.fixedType(state.item)
    val title = localizedString("med.inventory.editor.type.label")
    if (fixedType != null) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            HLCardLabel(title)
            Label(
                fixedType.localizedLabel, fixedType.glyph, Modifier.testTag("med.inventory.editor.type.fixed"), font = Font.hlBody, foregroundStyle = HLText.secondary,
            )
        }
    } else {
        HLFormPicker(
            title, state.containerType, { state.containerType = it }, MedicationContainerType.serverCases, Modifier.testTag("med.inventory.editor.type"),
            systemImage = { it.glyph },
        ) { it.localizedLabel }
    }
}

@Composable
private fun ExpiryCard(state: SupplyEditorState) = HLCard {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        Toggle(state.hasExpiry, { state.hasExpiry = it }, Modifier.testTag("med.inventory.editor.expiry")) { HLRowTitle(localizedString("med.inventory.editor.expiry.toggle")) }
        if (state.hasExpiry) {
            DatePicker(state.expiry, { state.expiry = it }, displayedComponents = setOf(DatePickerComponent.date)) {
                HLRowTitle(localizedString("med.inventory.editor.expiry.label"))
            }
        }
        // Everything else expires on the printed date, which the picker says already.
        if (state.containerType.usesFirstUseExpiryClock) {
            Text(state.containerType.localizedExpiryRule, HLTextRole.footnote, Modifier.testTag("med.inventory.editor.expiry.rule"))
        }
    }
}

/** Opened, taken back, used up. The sheet closes behind each, so unsaved input asks first. */
@Composable
private fun LifecycleCard(state: SupplyEditorState, onUpdate: suspend (MedicationInventoryPatch) -> HLError?) = HLCard {
    fun update(patch: MedicationInventoryPatch) = state.closing.run(state.isDirty) { Task { state.run { onUpdate(patch) } } }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
        HLCardLabel(localizedString("med.inventory.editor.lifecycle.label"))
        if (state.item?.firstUseAt == null) {
            HLLinkButton(
                localizedString("med.inventory.editor.firstuse.cta"), Modifier.testTag("med.inventory.editor.firstuse"), "play.circle",
                HLLinkButton.Alignment.leading, enabled = !state.isBusy,
            ) { update(MedicationInventoryPatch(markAsFirstUseAt = RecordPatchField.Set(HLClock.now()))) }
        } else {
            HLLinkButton(
                localizedString("med.inventory.editor.firstuse.clear.cta"), Modifier.testTag("med.inventory.editor.firstuse.clear"), "arrow.uturn.backward.circle",
                HLLinkButton.Alignment.leading, enabled = !state.isBusy,
            ) { update(MedicationInventoryPatch(markAsFirstUseAt = RecordPatchField.Clear)) }
        }
        if (state.item != null && !state.isCounted && state.item.state == "USED_UP") {
            // As on the web: how much is in it was never known, so it is a full one again. A counted one gets its number above.
            HLLinkButton(
                localizedString("med.inventory.editor.notusedup.cta"), Modifier.testTag("med.inventory.editor.notusedup"), "arrow.uturn.backward.circle",
                HLLinkButton.Alignment.leading, enabled = !state.isBusy,
            ) { update(MedicationInventoryPatch(unitsRemaining = state.item.unitsTotal ?: 1.0)) }
        } else {
            HLLinkButton(
                localizedString("med.inventory.editor.usedup.cta"), Modifier.testTag("med.inventory.editor.usedup"), "checkmark.circle",
                HLLinkButton.Alignment.leading, enabled = !state.isBusy,
            ) { update(MedicationInventoryPatch(markAsUsedUp = true)) }
        }
    }
}

// inlined: unitString: HLNumberField writes the number, and InventorySanity.validUnits seeds it
// inlined: font hlSubhead 0 of 1: DatePicker of the design system has the style of its row
