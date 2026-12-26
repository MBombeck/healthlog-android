package dev.healthlog.android.screens.labs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsRowValueText
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.BiomarkerUnitFactor
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.stores.LabScanRow
import dev.healthlog.android.stores.LabScanStore
import dev.healthlog.android.stores.LabScanUnitReading
import dev.healthlog.android.stores.landing
import dev.healthlog.android.stores.storedText
import dev.healthlog.android.stores.takesUnit
import dev.healthlog.android.stores.unitReading

/** What was read, one section a value. Everything can be corrected, linked, or left out before it is saved. */
@Composable
fun LabScanReviewList(scan: LabScanStore) {
    val offersNoUnit = remember { LabUnit.offersNoUnit() }
    var unitsTarget: Pair<BiomarkerDTO, String>? by remember { mutableStateOf(null) }
    // The fields stay as they are while the batch goes out.
    val open = scan.step != LabScanStore.Step.saving
    HLForm {
        HeaderSection(scan, open)
        for (row in scan.rows) {
            key(row.id) { RowSection(scan, row, offersNoUnit, open) { marker, unit -> unitsTarget = marker to unit } }
        }
    }
    Sheet(
        unitsTarget,
        onDismiss = {
            unitsTarget = null
            scan.refreshMarkerUnits()
        },
    ) { (marker, unit) -> BiomarkerUnitsSheet(scan.labs, marker, proposedUnit = unit) }
}

@Composable
private fun HeaderSection(scan: LabScanStore, open: Boolean) = Section(
    header = { HLSectionHeader(localizedString("labs.scan.review.header")) },
    footer = {
        // What the server could not read, one calm line each, before everything else.
        for (limit in scan.readLimits) Text(limit.message, Modifier.testTag("labs.ocr.limit"), foregroundStyle = HLText.primary)
        Text(localizedString("labs.scan.review.footer"))
        Text(localizedString("labs.scan.review.selected.%lld.%lld", scan.includedCount, scan.rows.size))
        scan.saveSummary?.let { Text(it, Modifier.testTag("labs.scan.review.summary"), foregroundStyle = HLText.primary) }
    },
) {
    DatePicker(
        scan.takenAt, { scan.takenAt = it }, Modifier.testTag("labs.scan.review.batchDate"), displayedComponents = setOf(DatePickerComponent.date), latest = scan.takenAtBound, enabled = open,
    ) { HLRowTitle(localizedString("labs.scan.review.batchDate")) }
    HLButton(
        localizedString("labs.scan.retake"), Modifier.testTag("labs.scan.retake"), systemImage = "camera", variant = HLButton.Variant.secondary, enabled = open, action = scan::retake,
    )
}

@Composable
private fun RowSection(scan: LabScanStore, row: LabScanRow, offersNoUnit: Boolean, open: Boolean, addUnit: (BiomarkerDTO, String) -> Unit) {
    fun edit(change: (LabScanRow) -> LabScanRow) = scan.edit(row.id, change)
    Section(header = { Flags(row) }, footer = { RowFooter(scan, row) }) {
        Toggle(row.isIncluded, { on -> edit { it.copy(isIncluded = on) } }, Modifier.testTag("labs.scan.review.include"), enabled = open) {
            HLRowTitle(localizedString("labs.scan.review.include"))
        }
        if (!row.isIncluded) return@Section
        if (!row.isLinked) {
            RowField("labs.scan.review.analyte", row.analyte, open, "labs.scan.review.analyte", KeyboardOptions(KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Next)) { text ->
                edit { it.copy(analyte = text) }
            }
        }
        MarkerLink(scan, row, open)
        LabResultTypePicker(row.resultType) { type -> if (open) edit { it.copy(resultType = type) } }
        if (row.resultType == LabResultType.numeric) {
            RowField("labs.add.value", row.value, open, "labs.scan.review.value", decimal) { text -> edit { it.copy(value = text) } }
        } else {
            TextField(
                localizedString("labs.form.qualitativePlaceholder"), row.qualitativeText, { text -> edit { it.copy(qualitativeText = text) } },
                Modifier.testTag("labs.scan.review.qualitative"), enabled = open,
            )
            LabQualitativeSuggestionChips(row.qualitativeText) { text -> if (open) edit { it.copy(qualitativeText = text) } }
        }
        UnitReading(scan, row, addUnit)
        if (!row.isLinked || row.showsPrintedUnit && row.takesUnit) {
            if (!row.noUnit) RowField("labs.add.unit", row.unit, open, "labs.scan.review.unit", plain) { text -> edit { it.copy(unit = text) } }
            if (offersNoUnit && !row.isLinked) LabNoUnitToggle(row.noUnit, open) { on -> edit { it.copy(noUnit = on) } }
        }
        if (!row.isLinked) {
            RowField("labs.add.referenceLow", row.referenceLow, open, "labs.scan.review.referenceLow", decimal) { text -> edit { it.copy(referenceLow = text) } }
            RowField("labs.add.referenceHigh", row.referenceHigh, open, "labs.scan.review.referenceHigh", decimal) { text -> edit { it.copy(referenceHigh = text) } }
        }
    }
}

private val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next)
private val plain = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Next)

@Composable
private fun RowField(key: String, text: String, enabled: Boolean, tag: String, keyboard: KeyboardOptions, onChange: (String) -> Unit) {
    val label = localizedString(key)
    HLFormField(label) { TextField(label, text, onChange, Modifier.testTag(tag), enabled = enabled, keyboardOptions = keyboard) }
}

/** The marker the value goes to, chosen on a page of the sheet. */
@Composable
private fun MarkerLink(scan: LabScanStore, row: LabScanRow, open: Boolean) {
    if (!row.isLinked && scan.labs.biomarkers.isEmpty()) return
    val stack = LocalHlSheetStack.current
    val title = localizedString("labs.add.biomarker.section")
    val chosen = row.biomarkerId?.let(scan::marker)?.name ?: if (row.isLinked) row.analyte else localizedString("labs.add.biomarker.none")
    HLSettingsActionRow(title, HLSettingsActionRow.Presents.push, Modifier.testTag("labs.scan.review.marker"), enabled = open, trailing = { HLSettingsRowValueText(chosen) }) {
        stack?.push(title) {
            LabScanMarkerPicker(scan::markers, row.biomarkerId) { marker ->
                scan.edit(row.id) { it.linked(to = marker) }
                stack.pop()
            }
        }
    }
}

/** What the marker makes of the printed unit, or the way to teach it that one. */
@Composable
private fun UnitReading(scan: LabScanStore, row: LabScanRow, addUnit: (BiomarkerDTO, String) -> Unit) {
    val markerUnit = row.markerUnit ?: return
    when (val reading = row.unitReading) {
        is LabScanUnitReading.Converts -> Column(Modifier.testTag("labs.scan.review.unitConverts").semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.xxs)) {
            Text(reading.factor.line(markerUnit = markerUnit), HLTextRole.footnote)
            reading.stored?.let { Text(localizedString("labs.scan.review.storedAs %@", LabScanRow.storedText(it, unit = markerUnit)), HLTextRole.footnote) }
        }
        is LabScanUnitReading.NotTaken -> {
            val marker = row.biomarkerId?.let(scan::marker)?.takeIf { BiomarkerUnitFactor.editable(on = it) } ?: return
            HLLinkButton(
                localizedString("labs.scan.review.addUnit %@ %@", LabUnit.display(reading.unit), marker.name), Modifier.testTag("labs.scan.review.addUnit"), systemImage = "plus",
                alignment = HLLinkButton.Alignment.leading,
            ) { addUnit(marker, reading.unit) }
        }
        null -> Unit
    }
}

@Composable
private fun Flags(row: LabScanRow) {
    val labels = listOfNotNull(
        if (row.isLowConfidence) localizedString("labs.scan.flag.lowConfidence") else null, if (row.isDuplicate) localizedString("labs.scan.flag.duplicate") else null,
    )
    if (labels.isNotEmpty()) HLFlowLayout(Modifier.padding(vertical = HLSpace.sm)) { for (label in labels) HLBadge(label, tone = HLBadge.Tone.info) }
}

@Composable
private fun RowFooter(scan: LabScanStore, row: LabScanRow) {
    row.refusal?.let { HLFormErrorText(it, Modifier.testTag("labs.scan.review.refusal")) }
    // No marker chosen, but the name alone puts the value under one.
    if (row.isIncluded) scan.landing(of = row)?.let { Text(localizedString("labs.scan.review.landsAt %@", it.name), HLTextRole.note, Modifier.testTag("labs.scan.review.landsAt")) }
    if (row.rawLine.isNotEmpty()) Text(row.rawLine, HLTextRole.footnote)
    // The name as printed, where only the marker's stands above.
    val shown = row.biomarkerId?.let(scan::marker)?.name ?: row.analyte
    LabScanStore.printedName(row.analyte, shown = shown, quote = row.rawLine)?.let { Text(it, HLTextRole.footnote) }
}

// inlined: headerSection, rowSection, analyteField, markerLink, resultField, unitField, unitReading, referenceFields, flags, flagLabels, footer: the parts above
// inlined: LabFormField, HLSpace.xs 0 of 1, HLSpace.sm 1 of 2, HLSpace.xxs 1 of 2: HLFormField, HLFormRow and Section have the gaps
