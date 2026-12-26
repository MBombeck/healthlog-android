package dev.healthlog.android.screens.documents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonPair
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDismissButton
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLInsightProse
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.documents.DocumentSuggestion
import dev.healthlog.android.models.documents.DocumentSummaryMode
import dev.healthlog.android.repositories.summary
import dev.healthlog.android.stores.suggest
import dev.healthlog.android.stores.summarise
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.value
import kotlinx.coroutines.CancellationException

/** Which suggestions were taken over: their row says so instead of offering it again. */
data class DocumentAssistApplied(val title: Boolean = false, val kind: Boolean = false, val date: Boolean = false)

/** What the person can ask the AI for. An answer opens as a card of its own under it. */
@Composable
internal fun DocumentDetailModel.AssistCard() = Column(Modifier.testTag("documents.assist.section"), Arrangement.spacedBy(HLLayout.cardGap)) {
    HLCard {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            HLButtonPair(
                primary = {
                    HLButton(
                        localizedString("documents.assist.suggest"), Modifier.testTag("documents.assist.suggest"), systemImage = "sparkles", variant = HLButton.Variant.secondary, isLoading = isSuggesting,
                    ) { Task { runSuggest() } }
                },
                secondary = {
                    HLButton(
                        localizedString("documents.summary.summarise"), Modifier.testTag("documents.summary.summarise"), systemImage = "text.alignleft", variant = HLButton.Variant.secondary,
                        isLoading = isSummarising && summaryMode == DocumentSummaryMode.summary,
                    ) { Task { runSummary(DocumentSummaryMode.summary) } }
                },
            )
            HLLinkButton(localizedString("documents.summary.showText"), Modifier.testTag("documents.summary.showText"), enabled = !isSummarising) { Task { runSummary(DocumentSummaryMode.text) } }
            suggestError?.let { HLFormErrorText(it) }
        }
    }
    suggestion?.let { SuggestionReview(it) }
    summaryMode?.let { SummaryPanel(it) }
}

@Composable
private fun DocumentDetailModel.SuggestionReview(said: DocumentSuggestion) = HLCard(
    localizedString("documents.assist.reviewTitle"), Modifier.testTag("documents.assist.review"), trailing = { HLDismissButton(label = localizedString("documents.assist.dismiss")) { suggestion = null } },
) {
    if (!said.hasAny) {
        HLEmptyNote(localizedString("documents.assist.empty"))
        return@HLCard
    }
    HLFactGroup {
        said.title?.takeIf { it.isNotEmpty() }?.let { title ->
            ReviewRow("documents.assist.suggestedTitle", title, suggestApplied.title, "documents.assist.useTitle") {
                titleDraft = title
                suggestApplied = suggestApplied.copy(title = true)
                commitTitle()
            }
        }
        said.kind?.let { kind ->
            ReviewRow("documents.assist.suggestedKind", DocumentKindMeta.label(kind), suggestApplied.kind, "documents.assist.apply") {
                if (commitKind(kind)) suggestApplied = suggestApplied.copy(kind = true)
            }
        }
        said.documentDate?.takeIf { it.isNotEmpty() }?.let { date ->
            ReviewRow("documents.assist.suggestedDate", DocumentFormat.mediumDate(date), suggestApplied.date, "documents.assist.apply") {
                if (commitSuggestedDay(date.take(10))) {
                    syncEditState(document)
                    suggestApplied = suggestApplied.copy(date = true)
                }
            }
        }
    }
}

/** The suggestion, and under it the way to take it over or the word that it was. */
@Composable
private fun ReviewRow(label: String, value: String, applied: Boolean, applyKey: String, apply: suspend () -> Unit) =
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xxs), Alignment.End) {
        HLFactRow(localizedString(label), value)
        if (applied) HLBadge(localizedString("documents.assist.applied"), icon = "checkmark", form = HLBadge.Form.text) else HLLinkButton(localizedString(applyKey)) { Task { apply() } }
    }

/** Only for this page, and never stored. */
@Composable
private fun DocumentDetailModel.SummaryPanel(mode: DocumentSummaryMode) = HLCard(
    localizedString(if (mode == DocumentSummaryMode.text) "documents.summary.textTitle" else "documents.summary.summaryTitle"), Modifier.testTag("documents.summary.panel"),
    trailing = {
        HLDismissButton(label = localizedString("documents.summary.close")) {
            summaryMode = null
            summary = null
            summaryError = null
        }
    },
) {
    val error = summaryError
    if (isSummarising) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            ProgressView(controlSize = ControlSize.small)
            Text(localizedString("documents.summary.working"), HLTextRole.factLabel)
        }
    } else if (error != null) {
        HLFormErrorText(error)
    } else {
        summary?.prose?.let { HLInsightProse(it) }
    }
}

private suspend fun DocumentDetailModel.runSuggest() {
    suggestError = null
    isSuggesting = true
    try {
        suggestion = store.suggest(documentId)
        suggestApplied = DocumentAssistApplied()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        suggestError = DocumentDetailScreen.assistErrorMessage(error)
    } finally {
        isSuggesting = false
    }
}

private suspend fun DocumentDetailModel.runSummary(mode: DocumentSummaryMode) {
    summaryError = null
    summary = null
    summaryMode = mode
    isSummarising = true
    try {
        summary = store.summarise(documentId, mode = mode)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        summaryError = DocumentDetailScreen.assistErrorMessage(error)
    } finally {
        isSummarising = false
    }
}

// inlined: applySuggestedTitle, applySuggestedKind, applySuggestedDate, assistErrorMessage: SuggestionReview and DocumentDetailScreen
// inlined: documents_detail_saveerror: DocumentDetailScreen+Sections
// inlined: documents_assist_erroroperatordisabled, documents_assist_errorrecordnotpermitted, documents_assist_errorprovider, documents_assist_errorratelimited, documents_assist_errorgeneric: DocumentDetailScreen
