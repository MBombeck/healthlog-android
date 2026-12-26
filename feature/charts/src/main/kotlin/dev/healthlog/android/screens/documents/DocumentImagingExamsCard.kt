package dev.healthlog.android.screens.documents

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.documents.DocumentImagingLink
import dev.healthlog.android.models.imaging.ImagingModule
import dev.healthlog.android.screens.imaging.ImagingExamRoute
import dev.healthlog.android.screens.imaging.ImagingSymbols
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.observed

/** The imaging exams a document belongs to, the oldest first. The link is changed at the exam. */
@Composable
fun DocumentImagingExamsCard(links: List<DocumentImagingLink>, container: AppContainer, open: (Any) -> Unit) {
    if (links.isEmpty()) return
    val opensExams = ImagingModule.isAvailable(container.moduleGate.modules, ServerFeatureKeys.observed.value)
    HLCard(localizedString("documents.detail.imagingExams"), Modifier.testTag("documents.detail.imagingExams"), layout = HLCardLayout.rows) {
        for (link in links) {
            key(link.examId) {
                val row = @Composable { modifier: Modifier ->
                    HLRow(link.title, modifier, detail = DocumentFormat.calendarDate(link.performedAt), leading = { HLRowGlyph(ImagingSymbols.module) })
                }
                val tag = Modifier.testTag("documents.detail.imagingExam")
                if (opensExams) HlRowLink({ open(ImagingExamRoute(link.examId)) }, tag) { row(Modifier) } else row(tag.semantics(mergeDescendants = true) {})
            }
        }
    }
}

// inlined: permissions: the page of the exam asks the container
// inlined: ImagingExamDetailScreen: MoreRoute, the stack belongs to the shell
