package dev.healthlog.android.screens.visits

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.Visit
import dev.healthlog.android.models.VisitQuestionsContract
import dev.healthlog.android.screens.shared.RecordUnreadState
import dev.healthlog.android.screens.shared.RelatedRecordsSection
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.RecordRefreshResult
import dev.healthlog.android.stores.VisitsStore
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.observed

/** One visit: when, where and with whom, then reason and outcome in full, its questions, and what is filed against it. */
@Composable
fun VisitDetailScreen(container: AppContainer, visitID: String, openRelated: (RelatedLink) -> (() -> Unit)?, onBack: () -> Unit) {
    val store = container.visitsStore
    val permissions = container.visitPermissions
    var editing: VisitSheetTarget? by remember { mutableStateOf(null) }
    var answer: RecordRefreshResult? by remember { mutableStateOf(null) }
    val read: suspend () -> Unit = { answer = store.refresh(visitID) }
    LaunchedEffect(visitID) { read() }
    val visit = store.visit(visitID)
    HlDeleteConfirmation {
        val actions = if (visit == null || !permissions.canManage) HLTabHeaderActions.none else pageActions(visit, store, edit = { editing = VisitSheetTarget.Edit(visitID) }, deleted = onBack)
        HLNavigationPage(onBack, Modifier.testTag("visits.detail"), title = visit?.let(VisitsPresentation::title) ?: localizedString("visits.title"), actions = actions) {
            HLPage {
                if (visit != null) {
                    VisitDetailContent(visit)
                    val isOpen = ServerFeatureKeys.isOpen(VisitQuestionsContract.featureKey, ServerFeatureKeys.observed.value)
                    if (VisitQuestionsCard.isShown(visit, permissions.canManage, hasUnsaved = store.refusedQuestions(visitID).isNotEmpty(), isOpen)) VisitQuestionsCard(store, visit, permissions.canManage)
                    RelatedRecordsSection(VisitsPresentation.related(visit), openRelated)
                    store.lastError?.let { HLFormErrorText(it) }
                } else {
                    RecordUnreadState(answer, VisitsPresentation.symbol, localizedString("visits.notFound"), "visits.detail.notFound", read)
                }
            }
        }
    }
    Sheet(editing, { editing = null }) { VisitSheet(container, it) }
}

@Composable
private fun pageActions(visit: Visit, store: VisitsStore, edit: () -> Unit, deleted: () -> Unit): HLTabHeaderActions {
    val entry = rememberDeleteMenuEntry(HLDeleteAction.undoable { if (store.delete(visit)) deleted() })
    return HLTabHeaderActions(
        HLTabHeaderAction.more(identifier = "visits.detail.menu") {
            Button(localized("visit.form.editTitle"), "pencil", identifier = "visits.detail.edit", action = edit)
            HLDeleteMenuItem(entry)
        },
    )
}

@Composable
fun VisitDetailContent(visit: Visit) {
    val who = visit.practitioner
    HLCard(modifier = Modifier.testTag("visits.detail.facts")) {
        HLFactGroup {
            HLFactRow(localizedString("visits.field.date"), HLDateFormat.dateTime(visit.occurredAt))
            VisitsPresentation.trimmed(who?.practice)?.let { HLFactRow(localizedString("visits.field.practice"), it) }
            VisitsPresentation.trimmed(who?.name)?.let { HLFactRow(localizedString("visits.field.doctor"), it) }
            VisitsPresentation.trimmed(who?.specialty)?.let { HLFactRow(localizedString("visits.field.specialty"), it) }
            HLFactRow(localizedString("visit.form.kind"), VisitsPresentation.kindName(visit.kind))
            VisitsPresentation.bodySite(visit)?.let { HLFactRow(localizedString("visits.field.bodySite"), it) }
            VisitsPresentation.statusName(visit.status)?.let { HLFactRow(localizedString("visit.form.status"), it) }
            visit.series?.let { HLFactRow(localizedString("series.form.series"), VisitsPresentation.seriesTitle(it.title), detail = VisitsPresentation.seriesSession(it)) }
        }
    }
    VisitNote("visits.field.reason", visit.reason, "visits.detail.reason")
    VisitNote("visits.field.outcome", visit.outcome, "visits.detail.outcome")
}

@Composable
private fun VisitNote(title: String, text: String?, tag: String) {
    val note = VisitsPresentation.note(text) ?: return
    HLSectionHeader(localizedString(title), rank = HLSectionRank.area)
    HLCard(modifier = Modifier.testTag(tag)) { VisitNoteText(note) }
}

/** The whole text as written, to read from top to bottom in the waiting room, and to copy. A dash or a star stays one. */
@Composable
fun VisitNoteText(text: String) = SelectionContainer { Text(text, HLTextRole.prose, Modifier.fillMaxWidth()) }

// omitted: isEmbedded, HLColumnHeader: the page beside the list of an iPad
