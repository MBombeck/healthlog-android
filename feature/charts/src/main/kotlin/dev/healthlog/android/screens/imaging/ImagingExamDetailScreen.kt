package dev.healthlog.android.screens.imaging

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLProseBlock
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.imaging.ImagingExam
import dev.healthlog.android.screens.shared.RecordUnreadState
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.ImagingStore
import dev.healthlog.android.stores.RecordRefreshResult
import dev.healthlog.android.stores.imagingStore
import dev.healthlog.android.util.localized

/** One exam, read by its id: from the list, from a document, or from a link. */
@Composable
fun ImagingExamDetailScreen(container: AppContainer, examID: String, openRelated: (RelatedLink) -> (() -> Unit)?, onBack: () -> Unit) {
    val store = container.imagingStore
    val permissions = container.imagingPermissions
    var editing: ImagingExam? by remember { mutableStateOf(null) }
    var answer: RecordRefreshResult? by remember { mutableStateOf(null) }
    val read: suspend () -> Unit = { answer = store.refresh(examID) }
    LaunchedEffect(examID) { read() }
    val exam = store.exam(examID)
    // The delete in the menu of the bar asks here.
    HlDeleteConfirmation {
        val actions = if (exam == null || !permissions.canManage) HLTabHeaderActions.none else pageActions(exam, store, edit = { editing = exam }, deleted = onBack)
        HLNavigationPage(onBack, Modifier.testTag("imaging.detail"), title = exam?.title ?: localizedString("imaging.title"), actions = actions) {
            HLPage {
                if (exam != null) {
                    ImagingExamDetailContent(exam, documentsOn = container.moduleGate.isEnabled(ModuleKey.inboundDocuments), openRelated)
                    store.lastError?.let { HLFormErrorText(it) }
                } else {
                    RecordUnreadState(answer, ImagingSymbols.module, localizedString("imaging.notFound"), "imaging.detail.notFound", read)
                }
            }
        }
    }
    Sheet(editing, onDismiss = { editing = null }) { ImagingExamSheet(container, it, permissions) }
}

@Composable
private fun pageActions(exam: ImagingExam, store: ImagingStore, edit: () -> Unit, deleted: () -> Unit): HLTabHeaderActions {
    val entry = rememberDeleteMenuEntry(ImagingExamDetailScreen.deleteAction { if (store.delete(exam)) deleted() })
    return HLTabHeaderActions(
        HLTabHeaderAction.more(identifier = "imaging.detail.menu") {
            Button(localized("imaging.editTitle"), "pencil", identifier = "imaging.detail.edit", action = edit)
            HLDeleteMenuItem(entry)
        },
    )
}

object ImagingExamDetailScreen {
    fun deleteAction(delete: suspend () -> Unit): HLDeleteAction = HLDeleteAction.confirmed(localized("imaging.deleteTitle"), localized("imaging.deleteDescription")) { delete() }
}

/** The facts, the conclusion in full, and the files where the vault is on. */
@Composable
fun ImagingExamDetailContent(exam: ImagingExam, documentsOn: Boolean, openRelated: (RelatedLink) -> (() -> Unit)?) {
    HLCard(modifier = Modifier.testTag("imaging.detail.facts")) {
        HLFactGroup {
            HLFactRow(localizedString("imaging.form.date"), ImagingPresentation.day(exam))
            exam.facility?.let { HLFactRow(localizedString("imaging.form.facility"), it) }
            exam.requestingDoctor?.let { HLFactRow(localizedString("imaging.form.requestingDoctor"), it) }
        }
    }
    exam.conclusion?.let { conclusion ->
        HLSectionHeader(localizedString("imaging.form.conclusion"), rank = HLSectionRank.area)
        HLCard(modifier = Modifier.testTag("imaging.detail.conclusion")) { HLProseBlock(conclusion) }
    }
    val files = ImagingPresentation.visibleDocuments(exam).map { ImagingLinkedFile(it) }
    if (!documentsOn || files.isEmpty()) return
    HLSectionHeader(localizedString("imaging.form.documents"), rank = HLSectionRank.area)
    HLCard(modifier = Modifier.testTag("imaging.detail.documents"), layout = HLCardLayout.rows) {
        for (file in files) {
            key(file.id) {
                val open = openRelated(RelatedLink(RelatedLink.Kind.document, recordID = file.id, label = file.title, date = file.date))
                if (open == null) ImagingFileRow(file) else HlRowLink(open) { ImagingFileRow(file) }
            }
        }
    }
}

// omitted: isEmbedded: the page beside the list of a wide window
// omitted: HLColumnHeader: the page beside the list of a wide window
// inlined: RelatedRecordDestination: openRelated, which the shell hands down
