package dev.healthlog.android.screens.documents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.HLAsyncListErrorRow
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsRowValueText
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.LocalIsEnabled
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.documents.ExtractedFactType
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.models.documents.stringValue
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.screens.labs.LabNoUnitToggle
import dev.healthlog.android.screens.labs.LabQualitativeSuggestionChips
import dev.healthlog.android.screens.labs.LabResultType
import dev.healthlog.android.screens.labs.LabResultTypePicker
import dev.healthlog.android.screens.labs.LabScanMarkerPicker
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.DocumentFactDraft
import dev.healthlog.android.stores.DocumentFactsReviewStore
import dev.healthlog.android.stores.LabScanStore
import dev.healthlog.android.stores.documentsStore
import dev.healthlog.android.stores.labsStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.value

/**
 * What was read from a document, one section for each fact: to take over, to
 * discard or to leave open. Nothing is written before the check mark.
 */
@Composable
fun DocumentFactsReviewSheet(document: InboundDocument, container: AppContainer) {
    val labs = container.labsStore
    val review = remember(document.id) { DocumentFactsReviewStore(document.id, container.documentsStore, markers = { labs.biomarkers }, labs = { labs.labs }, loadLabs = { labs.load() }) }
    LaunchedEffect(review) { review.load() }
    val action = if (review.rows.isEmpty()) {
        HLSheetAction.none
    } else {
        HLSheetAction.save(review.canConfirm) {
            val isDone = review.confirm()
            container.refreshRecords(review.writtenRecords)
            isDone
        }
    }
    // What is on its way to the server is not edited under it.
    HLSheetScaffold(localizedString("documents.review.title"), Modifier.testTag("documents.review"), action = action, isDirty = review.isDirty, isBusy = review.isSaving) {
        CompositionLocalProvider(LocalIsEnabled provides !review.isSaving) {
            HLForm {
                when (review.phase) {
                    DocumentFactsReviewStore.Phase.loading -> HLAsyncListSkeletonRows()
                    DocumentFactsReviewStore.Phase.failed -> HLAsyncListErrorRow { review.load() }
                    DocumentFactsReviewStore.Phase.ready ->
                        if (review.rows.isEmpty()) HlStateFreeArea { HLEmptyState("checkmark.circle", localizedString("documents.review.empty")) } else Facts(review, container)
                }
            }
        }
    }
}

@Composable
private fun Facts(review: DocumentFactsReviewStore, container: AppContainer) {
    val repeated = review.repeatedIDs
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
        Text(localizedString("documents.review.hint"), HLTextRole.footnote)
        review.message?.let { HLFormErrorText(it, Modifier.testTag("documents.review.message")) }
    }
    for (row in review.rows) key(row.id) { DocumentFactReviewSection(row, review, isKnown = row.id in repeated || container.keeps(row)) }
}

/** A condition or a medication the person has already: taking it over adds a second entry, so the row says it. Lab values repeat by day. */
private fun AppContainer.keeps(row: DocumentFactDraft): Boolean {
    val kept = when (row.fact.factType) {
        ExtractedFactType.condition -> illnessStore.episodes.map { it.label }
        ExtractedFactType.medicationStatement -> medicationsStore.medications.map { it.name }
        ExtractedFactType.observation, ExtractedFactType.unknown -> emptyList()
    }
    val name = LabScanStore.normalize(row.fields.name)
    return kept.any { LabScanStore.normalize(it) == name }
}

/** The lists that show what was written read themselves again. The sheet does not wait for them. */
private fun AppContainer.refreshRecords(written: Set<String>) {
    if (written.isEmpty()) return
    Task {
        if ("labResult" in written) labsStore.load()
        if ("illnessEpisode" in written) illnessStore.load()
        if ("medication" in written) medicationsStore.load(force = true)
    }
}

/** One fact: what the document says, the decision, and the fields once they are needed. */
@Composable
private fun DocumentFactReviewSection(row: DocumentFactDraft, review: DocumentFactsReviewStore, isKnown: Boolean) {
    val change: ((DocumentFactDraft) -> DocumentFactDraft) -> Unit = { review.change(row.id, it) }
    val shownName = review.marker(row.fields.biomarkerId)?.name ?: row.fields.name
    Section(Modifier.testTag("documents.review.fact"), header = { Flags(row, isKnown) }, footer = { SourceLines(row, shownName) }) {
        Summary(row, shownName)
        HLFormPicker(
            localizedString("documents.review.decision"), row.decision, { decision -> change { it.copy(decision = decision) } }, DocumentFactDraft.Decision.entries,
            Modifier.testTag("documents.review.decision"),
        ) { localizedString(it.label) }
        if (row.decision == DocumentFactDraft.Decision.approve) {
            if (row.showsFields) {
                Fields(row, review, shownName) { edit -> change { it.copy(fields = edit(it.fields)) } }
            } else {
                HLLinkButton(localizedString("Edit"), Modifier.testTag("documents.review.edit"), alignment = HLLinkButton.Alignment.leading) { change { it.copy(isEditing = true) } }
            }
            Problem(row)
            if (row.fact.factType == ExtractedFactType.medicationStatement) Text(localizedString("documents.review.medicationNote"), HLTextRole.note)
        }
    }
}

/** While the fields stand open they say name and value, and the row only names the kind. */
@Composable
private fun Summary(row: DocumentFactDraft, shownName: String) {
    val type = row.fact.factType
    if (row.decision == DocumentFactDraft.Decision.approve && row.showsFields) return HLRow(localizedString(type.label))
    val day = DocumentFactDraft.dayKey(type)?.let { DocumentFormat.mediumDate(row.fields.day.toString()) }
    HLRow(shownName, Modifier.semantics(mergeDescendants = true) {}, detail = HLRowDetail.joined(listOf(localizedString(type.label), day)), value = DocumentFactsReviewSheet.valueText(row))
}

@Composable
private fun Flags(row: DocumentFactDraft, isKnown: Boolean) {
    val labels = listOfNotNull(if (row.needsCheck) localizedString("labs.scan.flag.lowConfidence") else null, if (isKnown) localizedString("labs.scan.flag.duplicate") else null)
    if (labels.isNotEmpty()) HLFlowLayout(Modifier.padding(vertical = HLSpace.sm)) { for (label in labels) HLBadge(label, tone = HLBadge.Tone.info) }
}

/** The words of the document to compare with, and the name as read where nothing else here says it. */
@Composable
private fun SourceLines(row: DocumentFactDraft, shownName: String) {
    val quote = row.fact.quote
    if (quote != null) Text(quote, HLTextRole.footnote)
    LabScanStore.printedName(row.read.name, shown = shownName, quote = quote.orEmpty())?.let { Text(it, HLTextRole.footnote, Modifier.testTag("documents.review.printedName")) }
    row.fact.data["referenceText"]?.stringValue?.takeIf { it.isNotEmpty() }?.let { Text(localizedString("documents.review.statedRange %@", it), HLTextRole.footnote) }
}

@Composable
private fun Fields(row: DocumentFactDraft, review: DocumentFactsReviewStore, shownName: String, edit: ((DocumentFactDraft.Fields) -> DocumentFactDraft.Fields) -> Unit) {
    val type = row.fact.factType
    val fields = row.fields
    if (type == ExtractedFactType.observation) MarkerLink(row, review, shownName) { id -> edit { it.copy(biomarkerId = id) } }
    // A linked value goes by the name of its marker.
    if (fields.biomarkerId == null) Field(type.nameLabel, fields.name, "documents.review.name", words) { text -> edit { it.copy(name = text) } }
    if (type == ExtractedFactType.observation) Result(fields, edit)
    if (type == ExtractedFactType.medicationStatement) Field("med.form.dose.label", fields.dose, "documents.review.dose", plain) { text -> edit { it.copy(dose = text) } }
    if (DocumentFactDraft.dayKey(type) != null) {
        val zone = DocumentDetailScreen.filingPickerZone
        DatePicker(
            fields.day.atStartOfDay(zone).toInstant(), { picked -> edit { it.copy(day = picked.atZone(zone).toLocalDate()) } }, Modifier.testTag("documents.review.day"), setOf(DatePickerComponent.date),
            zone = zone,
        ) { HLRowTitle(localizedString(if (type == ExtractedFactType.condition) "illness.add.section.onset" else "documents.assist.suggestedDate")) }
    }
}

private val words = KeyboardOptions(KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Next)
private val plain = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Next)
private val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next)

@Composable
private fun Field(key: String, text: String, tag: String, keyboard: KeyboardOptions, onChange: (String) -> Unit) {
    val label = localizedString(key)
    HLFormField(label) { TextField(label, text, onChange, Modifier.testTag(tag), enabled = LocalIsEnabled.current, keyboardOptions = keyboard) }
}

/** The marker the value goes to, chosen on a page of the sheet. Where the server found one by its name, another can be chosen, but not none. */
@Composable
private fun MarkerLink(row: DocumentFactDraft, review: DocumentFactsReviewStore, shownName: String, choose: (String?) -> Unit) {
    val isLinked = row.fields.biomarkerId != null
    if (!row.fact.takesMarker || !isLinked && review.markers(row, "").isEmpty()) return
    val stack = LocalHlSheetStack.current
    val title = localizedString("labs.add.biomarker.section")
    HLSettingsActionRow(
        title, HLSettingsActionRow.Presents.push, Modifier.testTag("documents.review.marker"), enabled = LocalIsEnabled.current,
        trailing = { HLSettingsRowValueText(if (isLinked) shownName else LabScanMarkerPicker.noneTitle) },
    ) {
        stack?.push(title) {
            LabScanMarkerPicker({ review.markers(row, it) }, row.fields.biomarkerId, allowsNone = row.fact.biomarkerId == null) { marker ->
                choose(marker?.id)
                stack.pop()
            }
        }
    }
}

@Composable
private fun Result(fields: DocumentFactDraft.Fields, edit: ((DocumentFactDraft.Fields) -> DocumentFactDraft.Fields) -> Unit) {
    LabResultTypePicker(fields.resultType) { type -> edit { it.copy(resultType = type) } }
    if (fields.resultType == LabResultType.qualitative) {
        TextField(
            localizedString("labs.form.qualitativePlaceholder"), fields.valueText, { text -> edit { it.copy(valueText = text) } }, Modifier.testTag("documents.review.valueText"),
            enabled = LocalIsEnabled.current,
        )
        LabQualitativeSuggestionChips(fields.valueText) { text -> edit { it.copy(valueText = text) } }
        return
    }
    Field("labs.add.value", fields.value, "documents.review.value", decimal) { text -> edit { it.copy(value = text) } }
    if (!fields.noUnit) Field("labs.add.unit", fields.unit, "documents.review.unit", plain) { text -> edit { it.copy(unit = text) } }
    if (LabUnit.offersNoUnit(current = if (fields.noUnit) LabUnit.unity else null)) LabNoUnitToggle(fields.noUnit, LocalIsEnabled.current) { on -> edit { it.copy(noUnit = on) } }
}

/** What stands in the way of taking it over. */
@Composable
private fun Problem(row: DocumentFactDraft) {
    val failure = row.failure
    when {
        failure != null -> HLFormErrorText(failure.message, Modifier.testTag("documents.review.failure"))
        row.missing == DocumentFactDraft.Missing.unit -> HLFormErrorText(DocumentFactDraft.Failure.unitRequired.message)
        row.missing == DocumentFactDraft.Missing.content -> HLFormErrorText(localizedString("documents.review.missing"))
        row.needsCheck -> Text(localizedString("documents.review.needsCheck"), HLTextRole.note)
    }
}

object DocumentFactsReviewSheet {
    fun valueText(row: DocumentFactDraft): String? {
        val fields = row.fields
        return when (row.fact.factType) {
            ExtractedFactType.observation ->
                if (fields.resultType == LabResultType.qualitative) fields.valueText else LabUnit.appending(if (fields.noUnit) null else fields.unit, to = fields.value)
            ExtractedFactType.medicationStatement -> fields.dose
            ExtractedFactType.condition, ExtractedFactType.unknown -> ""
        }.ifEmpty { null }
    }
}

private val DocumentFactDraft.Decision.label: String
    get() = when (this) {
        DocumentFactDraft.Decision.approve -> "documents.review.approve"
        DocumentFactDraft.Decision.reject -> "documents.review.reject"
        DocumentFactDraft.Decision.later -> "documents.review.later"
    }

private val ExtractedFactType.label: String
    get() = when (this) {
        ExtractedFactType.condition -> "related.kind.conditionEpisode"
        ExtractedFactType.medicationStatement -> "related.kind.medication"
        ExtractedFactType.observation, ExtractedFactType.unknown -> "related.kind.labResult"
    }

private val ExtractedFactType.nameLabel: String get() = if (this == ExtractedFactType.observation) "labs.scan.review.analyte" else "Name"

// inlined: content, open, isKnown, refreshRecords, summary, dayText, flags, sourceLines, markerLink, result, problem: the parts above
// inlined: store: the parts above get it as their receiver or argument
// inlined: hlFreeAreaListRow: HlStateFreeArea
// inlined: HLSpace.sm 1 of 2, HLSpace.xxs 0 of 1: the gaps of the fact row
// inlined: role factLabel 0 of 1: the value of HLRow
