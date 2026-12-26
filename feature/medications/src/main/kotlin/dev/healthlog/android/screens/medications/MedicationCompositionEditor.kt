package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.FeatureDisabledCard
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLConfirmPage
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLHitTarget
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextLink
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.MenuPicker
import dev.healthlog.android.designsystem.Picker
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.NutrientDisplay
import dev.healthlog.android.models.NutrientServerCatalog
import dev.healthlog.android.models.SupplementLabelProposal
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.ingredientUnitGlyph
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Task

/**
 * What one tablet or capsule contains: one row per nutrient, saved as a whole.
 * After it the page of the medication reads it again.
 */
@Composable
fun MedicationCompositionEditor(model: MedicationCompositionEditorModel, offersLabelPhoto: Boolean, onSaved: suspend () -> Unit) {
    LaunchedEffect(model) { model.loadCatalog() }
    DisposableEffect(model) { onDispose { model.cancelRead() } }
    HLConfirmPage(
        localizedString("medications.composition.edit.title"),
        HLSheetAction.save(isEnabled = model.canSave) {
            if (!model.save()) return@save false
            onSaved()
            true
        },
        identifier = "medications.composition.edit.save",
        isDirty = model.hasChanges,
        isBusy = model.isSaving,
    ) {
        HLForm {
            when (val state = model.catalogState) {
                MedicationCompositionEditorModel.CatalogState.Loading -> Section {
                    val spoken = localizedString("medications.composition.edit.loading")
                    Box(Modifier.fillMaxWidth().heightIn(min = HLHitTarget.minimum).semantics { contentDescription = spoken }, Alignment.Center) { HLInlineProgress() }
                }
                is MedicationCompositionEditorModel.CatalogState.Disabled -> Section {
                    FeatureDisabledCard(Modifier.testTag("medications.composition.edit.disabled"), reason = state.reason)
                }
                MedicationCompositionEditorModel.CatalogState.Failed -> Section {
                    Text(localizedString("medications.composition.edit.catalogFailed"), foregroundStyle = HLText.secondary)
                    HLTextLink(HLControlWord.retry.text, Modifier.testTag("medications.composition.edit.retry")) { Task { model.retryCatalog() } }
                }
                is MedicationCompositionEditorModel.CatalogState.Loaded -> {
                    if (offersLabelPhoto) SupplementLabelCapture(model)
                    model.proposal?.let { ProposalSection(it) }
                    RowsSection(model, state.catalog)
                }
            }
        }
    }
}

@Composable
private fun ProposalSection(proposal: SupplementLabelProposal) = Section(Modifier.testTag("medications.composition.label.proposal")) {
    Text(localizedString("medications.composition.label.reviewNote"), font = Font.hlSubhead)
    proposal.servingNote?.let { Text(localizedString("medications.composition.label.servingNote %@", it), HLTextRole.rowSubtitle) }
    if (proposal.unmatched.isNotEmpty()) {
        Column(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("medications.composition.label.unmatchedList"),
            Arrangement.spacedBy(HLSpace.xxs),
        ) {
            Text(localizedString("medications.composition.label.unmatched"), HLTextRole.rowSubtitle)
            for (text in proposal.unmatched) Text(text, font = Font.hlCaption, foregroundStyle = HLText.primary)
        }
    }
}

@Composable
private fun RowsSection(model: MedicationCompositionEditorModel, catalog: NutrientServerCatalog) = Section(
    header = { HLSectionHeader(localizedString("medications.composition.edit.rowsHeader")) },
    footer = { Text(localizedString("medications.composition.edit.footer"), font = Font.hlCaption) },
) {
    if (model.rows.isEmpty()) Text(localizedString("medications.composition.edit.empty"), foregroundStyle = HLText.secondary)
    model.rows.forEachIndexed { index, row ->
        key(row.id) { MedicationCompositionRowEditor(model, row, catalog, Modifier.testTag("medications.composition.edit.row.$index")) }
    }
    HLSettingsActionRow(
        localizedString("medications.composition.edit.addRow"), HLSettingsActionRow.Presents.create, Modifier.testTag("medications.composition.edit.addRow"),
        enabled = model.canAddRow,
    ) { model.addRow() }
    model.saveError?.let { HLFormErrorText(it, Modifier.testTag("medications.composition.edit.error"), Font.hlCaption) }
}

/** One line: nutrient, amount and unit, and the way to take it out. Under each other at very large text. */
@Composable
fun MedicationCompositionRowEditor(
    model: MedicationCompositionEditorModel,
    row: MedicationCompositionEditorModel.Row,
    catalog: NutrientServerCatalog,
    modifier: Modifier = Modifier,
) {
    val isLarge = LocalDynamicTypeSize.current.isAccessibilitySize
    val name = catalog.entry(row.nutrient)?.displayName ?: localizedString("medications.composition.edit.nutrient")
    Column(modifier.fillMaxWidth().padding(vertical = HLSpace.xxs), Arrangement.spacedBy(HLSpace.sm)) {
        if (isLarge) {
            NutrientPicker(model, row, catalog)
        } else {
            // The minus stands first, so it never meets the sign of the picker.
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
                RemoveButton(model, row, name, HLDeleteButton.Form.remove)
                Box(Modifier.weight(1f)) { NutrientPicker(model, row, catalog) }
            }
        }
        // The amount starts under the nutrient, past the minus.
        val inset = Modifier.fillMaxWidth().padding(start = if (isLarge) 0.dp else HLHitTarget.minimum + HLSpace.sm)
        if (isLarge) {
            Column(inset, Arrangement.spacedBy(HLSpace.xs)) {
                AmountField(model, row, name)
                UnitPicker(model, row, catalog, name)
            }
        } else {
            Row(inset, Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { AmountField(model, row, name) }
                UnitPicker(model, row, catalog, name)
            }
        }
        if (isLarge) RemoveButton(model, row, name, HLDeleteButton.Form.row)
        if (row.needsCheck) Text(localizedString("medications.composition.label.lowConfidence"), HLTextRole.rowStatus, status = HLColor.statusWarn)
        row.allowedUnits?.let { allowed ->
            val units = LocaleFormats.current.orList(allowed.map { NutrientDisplay.ingredientUnitGlyph(it) }, LocalLocale.current.platformLocale)
            HLFormErrorText(localizedString("medications.composition.edit.allowedUnits %@", units), font = Font.hlCaption)
        }
    }
}

/** Takes a line out of the draft; nothing stored goes until the page is saved. */
@Composable
private fun RemoveButton(model: MedicationCompositionEditorModel, row: MedicationCompositionEditorModel.Row, name: String, form: HLDeleteButton.Form) =
    HLDeleteButton(
        form, HLDeleteAction.undoable { model.remove(row.id) }, title = localizedString("medications.composition.edit.removeRow %@", name), enabled = !model.isBusy,
    )

@Composable
private fun AmountField(model: MedicationCompositionEditorModel, row: MedicationCompositionEditorModel.Row, name: String) {
    val spoken = localizedString("medications.composition.edit.amountOf %@", name)
    TextField(
        localizedString("medications.composition.edit.amount"), row.amountText, { model.setAmount(it, row.id) },
        Modifier.fillMaxWidth().semantics { contentDescription = spoken }, enabled = !model.isBusy,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

@Composable
private fun NutrientPicker(model: MedicationCompositionEditorModel, row: MedicationCompositionEditorModel.Row, catalog: NutrientServerCatalog) {
    val taken = model.takenCodes(except = row.id)
    val codes = (if (row.nutrient.isEmpty()) listOf("") else emptyList()) + catalog.ingredientEntries.map { it.code }.filterNot { it in taken }
    val choose = localizedString("medications.composition.edit.choose")
    Picker(
        localizedString("medications.composition.edit.nutrient"), codes, row.nutrient, { model.choose(it, row.id) },
        { code -> catalog.entry(code)?.displayName ?: choose }, Modifier.fillMaxWidth(), enabled = !model.isBusy,
    )
}

@Composable
private fun UnitPicker(model: MedicationCompositionEditorModel, row: MedicationCompositionEditorModel.Row, catalog: NutrientServerCatalog, name: String) {
    val offered = catalog.entry(row.nutrient)?.offeredUnits
    MenuPicker(
        localizedString("medications.composition.edit.unitOf %@", name),
        if (offered != null && row.unit in offered) offered else listOf(row.unit) + offered.orEmpty(),
        row.unit,
        { model.setUnit(it, row.id) },
        { if (it.isEmpty()) "" else NutrientDisplay.ingredientUnitGlyph(it) },
        enabled = !model.isBusy && offered != null,
    )
}

// inlined: removeButton, nutrientPicker, unitPicker, name, entry, proposalSection, rowsSection: composables of the file
// inlined: HLRowTitle, hlConfirmBar: the menus and HLNavigationPage of the design system
// omitted: medications_composition_edit_unit: iOS hides this label and speaks the longer one, which is here
