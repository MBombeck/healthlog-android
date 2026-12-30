package dev.healthlog.android.screens.documents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLInsightProse
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextField
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.documents.DocumentKind
import dev.healthlog.android.models.documents.DocumentPatch
import dev.healthlog.android.models.documents.InboundDocumentDetail
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.stores.contentIndexEnabled
import dev.healthlog.android.stores.readLabValues
import dev.healthlog.android.stores.updateMetadata
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.observed
import java.time.LocalDate
import kotlinx.coroutines.CancellationException

// MARK: - The summary

/** What the server wrote once after the upload. While it is still to come, one line says so, or why it does not. */
@Composable
internal fun DocumentDetailModel.SummarySection() {
    val prose = document.resolvedSummary
    if (prose == null && !contentIndexEnabled) return
    HLSectionHeader(localizedString("documents.detail.summary.aiTitle"), rank = HLSectionRank.area)
    if (prose != null) {
        HLCard(modifier = Modifier.testTag("documents.detail.summary")) {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
                HLInsightProse(prose, color = HLText.primary)
                document.summaryGeneratedAt?.takeIf { it.isNotEmpty() }?.let { Text(DocumentFormat.mediumDate(it), HLTextRole.footnote) }
            }
        }
        return
    }
    val notice = summaryNotice
    HLCard(modifier = Modifier.testTag(if (notice == null) "documents.detail.summary.pending" else "documents.detail.summary.notice").semantics(mergeDescendants = true) {}) {
        if (notice != null) {
            Text(notice.message, HLTextRole.factLabel, Modifier.fillMaxWidth())
        } else {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
                ProgressView(controlSize = ControlSize.small)
                Text(localizedString("documents.detail.summary.pending"), HLTextRole.factLabel, Modifier.weight(1f))
            }
        }
    }
}

/** What stands for the spinner: "too large" as the server noted it, else what reading ran into. */
internal val DocumentDetailModel.summaryNotice: DocumentReadNotice?
    get() = if (document.isTooLargeToRead && !document.hasContentIndex) DocumentReadNotice.tooLarge else readNotice

/** The server could not make out the text. Gone once something read the document after all. */
@Composable
internal fun DocumentDetailModel.OcrFailedNote() {
    if (!document.ocrFailed || document.hasContentIndex) return
    HLCard(modifier = Modifier.testTag("documents.detail.ocrFailed").semantics(mergeDescendants = true) {}) { Text(DocumentReadNotice.ocrFailed.message, HLTextRole.factLabel, Modifier.fillMaxWidth()) }
}

// MARK: - What was read from it

/** First what waits for a decision, then the way to the lab values that were confirmed. A read that stopped early says so above both. */
@Composable
internal fun DocumentDetailModel.LabValuesSection(openLabs: () -> Unit) {
    val confirmed = if (labsModuleEnabled) InboundDocumentDetail.confirmedLabFactCount(facts) else 0
    val waiting = if (reviewsFacts) InboundDocumentDetail.pendingFacts(facts).size else 0
    val showsNote = extractionIncomplete && labsModuleEnabled
    val featureOpen = ServerFeatureKeys.isOpen(ServerFeatureKey.documentLabValues, ServerFeatureKeys.observed.value)
    val showsRead = reviewsFacts && DocumentDetailScreen.offersLabValuesRead(document, facts, featureOpen, labsModuleEnabled)
    val message = labValuesMessage
    if (!showsNote && confirmed == 0 && !showsRead && waiting == 0 && message == null) return
    HLCard {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            if (showsRead) {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                    HLButton(
                        localizedString("documents.labValues.readLocally"), Modifier.testTag("documents.detail.readLabValues"), systemImage = "text.viewfinder", variant = HLButton.Variant.secondary,
                        isLoading = isReadingLabValues,
                    ) { Task { findLabValues() } }
                    Text(localizedString("documents.labValues.readLocally.hint"), HLTextRole.footnote)
                }
            }
            if (message != null) Text(message, HLTextRole.rowSubtitle, Modifier.testTag("documents.detail.labValuesMessage"))
            if (showsNote) HLEmptyNote(localizedString("documents.detail.extractIncomplete"), Modifier.testTag("documents.detail.extractIncomplete"))
            if (waiting > 0) {
                HLSettingsActionRow(
                    localizedString("documents.review.open %lld", waiting), HLSettingsActionRow.Presents.sheet, Modifier.testTag("documents.detail.reviewFacts"), icon = "checklist",
                ) { sheet = DocumentPageSheet.facts(document) }
            }
            if (confirmed > 0) {
                HlRowLink(openLabs, Modifier.testTag("documents.detail.labValues")) {
                    HLRow(localizedString("documents.detail.labValuesLink", confirmed), accessory = HLRowAccessory.Chevron, leading = { HLRowGlyph("testtube.2") })
                }
            }
        }
    }
}

/** Opens the review of what it finds. Nothing is a lab value before it was confirmed there. */
internal suspend fun DocumentDetailModel.findLabValues() {
    if (isReadingLabValues) return
    isReadingLabValues = true
    labValuesMessage = null
    try {
        val detail = store.readLabValues(documentId)
        document = detail.document
        facts = detail.facts
        extractionIncomplete = detail.extractionIncomplete
        if (InboundDocumentDetail.labFactCount(detail.facts) == 0) labValuesMessage = localized("documents.labValues.none") else if (sheet == null) sheet = DocumentPageSheet.facts(document)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        labValuesMessage = localized("documents.labValues.failed")
    } finally {
        isReadingLabValues = false
    }
}

// MARK: - The details

@Composable
internal fun DocumentDetailModel.MetadataCard() {
    // What was typed is kept, by leaving the field and by leaving the page.
    DisposableEffect(this) { onDispose { Task { commitTitle() } } }
    val keyboard = LocalFocusManager.current
    HLCard {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
            HLTextField(
                localizedString("documents.detail.titleLabel"), titleDraft, { titleDraft = it }, HLTextField.Kind.plain,
                Modifier.testTag("documents.detail.title").onFocusChanged {
                    if (titleFocused && !it.isFocused) Task { commitTitle() }
                    titleFocused = it.isFocused
                },
                imeAction = ImeAction.Done, keyboardActions = KeyboardActions(onDone = { keyboard.clearFocus() }),
            )
            HLFormPicker(localizedString("documents.detail.kindLabel"), document.kind, { Task { commitKind(it) } }, DocumentKindMeta.order, Modifier.testTag("documents.detail.kind")) {
                DocumentKindMeta.label(it)
            }
            DocumentFilingDateRow(filingDay) {
                filingDay = it
                Task { commitDate() }
            }
            if (document.isScheduledReport) Text(localizedString("documents.detail.scheduledReport"), HLTextRole.rowSubtitle, Modifier.testTag("documents.detail.scheduledReport"))
            Text(localizedString("documents.detail.uploadedMeta", DocumentFormat.mediumDate(document.createdAt), DocumentFormat.bytes(document.byteSize)), HLTextRole.rowSubtitle)
        }
    }
}

/** The conditions as tags, and linking as a row. Without any there is nothing to say. */
@Composable
internal fun DocumentDetailModel.ConditionsCard() {
    if (document.conditionLinks.isEmpty() && availableEpisodes.isEmpty()) return
    HLCard(localizedString("documents.detail.conditionsLabel")) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            if (document.conditionLinks.isNotEmpty()) HLFlowLayout(spacing = HLSpace.xs) { for (link in document.conditionLinks) HLBadge(link.name) }
            HLSettingsActionRow(
                localizedString("documents.detail.linkCondition"), HLSettingsActionRow.Presents.sheet, Modifier.testTag("documents.detail.linkCondition"), icon = "link",
                enabled = availableEpisodes.isNotEmpty(),
            ) { sheet = DocumentPageSheet.conditions(document) }
        }
    }
}

// MARK: - Saving

private suspend fun DocumentDetailModel.commit(patch: DocumentPatch): Boolean {
    val detail = store.updateMetadata(documentId, patch)
    if (detail == null) actionError = localized("documents.detail.saveError") else document = detail.document
    return detail != null
}

internal suspend fun DocumentDetailModel.commitTitle() {
    val title = titleDraft.trim().ifEmpty { null }
    if (title != document.title) commit(DocumentPatch.title(title))
}

internal suspend fun DocumentDetailModel.commitKind(kind: DocumentKind): Boolean = kind == document.kind || commit(DocumentPatch.kind(kind))

private suspend fun DocumentDetailModel.commitDate() {
    val day = filingDay.toString()
    if (DocumentDetailScreen.shouldCommitDay(day, document.documentDate, syncedDay) && commit(DocumentPatch.documentDate(day))) syncedDay = day
}

internal suspend fun DocumentDetailModel.commitSuggestedDay(day: String): Boolean = commit(DocumentPatch.documentDate(day))

internal suspend fun DocumentDetailModel.applyConditionLinks(ids: Set<String>): Boolean = commit(DocumentPatch.episodeIds(ids.toList()))

// MARK: - DocumentConditionLinkEditor

object DocumentConditionLinkEditor {
    /** The most one document is linked to. */
    const val limit = 20

    fun toggled(selection: Set<String>, id: String): Set<String> = if (id in selection) selection - id else if (selection.size < limit) selection + id else selection
}

/** The conditions of a document: any number is marked, and the check mark saves the whole set. */
@Composable
fun DocumentConditionLinkEditor(linked: Set<String>, available: List<IllnessEpisodeDTO>, onCommit: (Set<String>) -> Unit) {
    var selection by remember { mutableStateOf(linked) }
    val action = HLSheetAction.save(selection != linked) {
        onCommit(selection)
        true
    }
    HLSheetScaffold(localizedString("documents.detail.conditionsSheetTitle"), action = action, isDirty = selection != linked) {
        HLForm {
            if (available.isEmpty()) {
                HlStateFreeArea { HLEmptyState("cross.case", localizedString("documents.linkPicker.noEpisodes")) }
            } else {
                Section {
                    for (episode in available) {
                        key(episode.id) {
                            HLChoiceRow(episode.label, isSelected = episode.id in selection, mode = HLChoiceRow.Mode.multiple) { selection = DocumentConditionLinkEditor.toggled(selection, episode.id) }
                        }
                    }
                }
            }
        }
    }
}

/** The day a document is filed under. */
@Composable
fun DocumentFilingDateRow(day: LocalDate, onChange: (LocalDate) -> Unit) = DatePicker(
    day.atStartOfDay(DocumentDetailScreen.filingPickerZone).toInstant(), { onChange(it.atZone(DocumentDetailScreen.filingPickerZone).toLocalDate()) },
    Modifier.testTag("documents.detail.date"), setOf(DatePickerComponent.date), zone = DocumentDetailScreen.filingPickerZone,
) { HLRowTitle(localizedString("documents.detail.dateLabel")) }

// inlined: labValuesReadAction, openFactsReview: LabValuesSection
// inlined: linkedEpisodeIds: ConditionPicker gets the chosen ones
// inlined: LabsScreen: MoreRoute.labs, the stack belongs to the shell
// inlined: HLSpace.xs 3 of 5: the gap of HLRow
