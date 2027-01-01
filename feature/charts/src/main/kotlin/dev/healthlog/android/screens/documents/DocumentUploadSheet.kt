package dev.healthlog.android.screens.documents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.error
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowPicture
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.documents.DocumentImportOutcome
import dev.healthlog.android.models.documents.DocumentOperationError
import dev.healthlog.android.models.documents.DocumentUploadError
import dev.healthlog.android.repositories.index
import dev.healthlog.android.screens.labs.LabScanPage
import dev.healthlog.android.services.AvatarImageProcessor
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.DocumentThumbnails
import dev.healthlog.android.stores.documentsStore
import dev.healthlog.android.util.localized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The way into the vault: a file, the pages of a paper photographed one after the
 * other, or photos. Opened from a condition, everything is linked to that. What
 * another app shared waits here for a yes.
 */
@Composable
fun DocumentUploadSheet(container: AppContainer, target: DocumentIntake.Target = DocumentIntake.Target(), intake: DocumentIntake = documentIntake(container)) {
    val store = container.documentsStore
    val dismiss = LocalDismiss.current
    LaunchedEffect(intake, target) { intake.opened(target) }
    OnChange(intake.completed) { _, _ -> dismiss() }
    // Said by the bar, before a picker opens for bytes that cannot be stored; also when a file found no room any more.
    val noRoom = store.usage?.let { DocumentUploadSheet.message(DocumentUploadError.QuotaExceeded(quotaBytes = it.quotaBytes, usedBytes = it.usedBytes)) }
    val isFull = store.usage?.let { it.remainingBytes <= 0 } == true
    val sourcesOpen = !intake.isUploading && !isFull
    HLSheetScaffold(localizedString("documents.pageUpload"), isDirty = intake.hasWaiting, onClose = intake::closed) {
        HLPage(Modifier.testTag("documents.upload.sheet")) {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
                Text(localizedString("documents.upload.heading"), font = Font.hlTitle3, foregroundStyle = HLText.primary)
                if (store.usage != null) Text(intake.acceptedExtensions.joinToString(", "), HLTextRole.factLabel)
            }
            store.usage?.let { DocumentUsageBar(it, isFull = isFull || intake.error == noRoom) }
            if (intake.hasWaiting) Waiting(intake, sourcesOpen) else Sources(intake, sourcesOpen)
            if (intake.isUploading) Box(Modifier.fillMaxWidth(), Alignment.Center) { HLInlineProgress(localizedString("documents.upload.uploading")) }
            intake.error?.takeIf { it != noRoom }?.let { HLFormErrorText(it, Modifier.testTag("documents.upload.error")) }
            if (intake.refused.isNotEmpty() && !intake.isUploading) {
                HLButton(
                    localizedString("async.list.error.retry"), Modifier.testTag("documents.upload.retry"), systemImage = "arrow.clockwise", variant = HLButton.Variant.secondary, action = intake::retry,
                )
            }
        }
    }
}

@Composable
private fun Sources(intake: DocumentIntake, enabled: Boolean) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
    val wide = Modifier.fillMaxWidth()
    HLButton(localizedString("documents.upload.browse"), wide.testTag("documents.upload.browse"), systemImage = "folder", variant = HLButton.Variant.primary, enabled = enabled, action = intake::pickFiles)
    if (intake.hasCamera) {
        HLButton(localizedString("documents.upload.scan"), wide.testTag("documents.upload.scan"), systemImage = "doc.viewfinder", variant = HLButton.Variant.secondary, enabled = enabled, action = intake::takePhoto)
    }
    HLButton(
        localizedString("documents.upload.photos"), wide.testTag("documents.upload.photos"), systemImage = "photo.on.rectangle", variant = HLButton.Variant.secondary, enabled = enabled,
        action = intake::pickPhotos,
    )
}

/** What was photographed or shared, before it goes out. The camera of the phone takes one page at a time. */
@Composable
private fun Waiting(intake: DocumentIntake, enabled: Boolean) {
    HLCard(layout = HLCardLayout.rows) {
        intake.pages.forEachIndexed { index, page ->
            WaitingRow("scan-${index + 1}.jpg", remove = { intake.removePage(index) }) { PagePicture(page) }
        }
        intake.shared.forEachIndexed { index, file -> WaitingRow(file.name, remove = { intake.removeShared(index) }) { HLRowGlyph("doc.text") } }
    }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        HLButton(
            localizedString("documents.pageUpload"), Modifier.fillMaxWidth().testTag("documents.upload.confirm"), systemImage = "arrow.up.doc", variant = HLButton.Variant.primary, enabled = enabled,
            action = intake::uploadWaiting,
        )
        if (intake.pages.isNotEmpty() && intake.hasCamera) {
            HLButton(
                localizedString("android.documents.nextPage"), Modifier.fillMaxWidth().testTag("documents.upload.nextPage"), systemImage = "doc.viewfinder", variant = HLButton.Variant.secondary,
                enabled = enabled, action = intake::takePhoto,
            )
        }
    }
}

@Composable
private fun WaitingRow(name: String, remove: () -> Unit, leading: @Composable () -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
    Box(Modifier.weight(1f)) { HLRow(name, Modifier.testTag("documents.upload.waiting"), leading = leading) }
    HLDeleteButton(HLDeleteButton.Form.remove, HLDeleteAction.undoable { remove() })
}

@Composable
private fun PagePicture(page: LabScanPage) {
    var picture by remember(page) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(page) {
        picture = withContext(Dispatchers.Default) { AvatarImageProcessor.decode(page.jpeg.toByteArray(), maxDimension = DocumentThumbnails.maxPixelSize)?.asImageBitmap() }
    }
    HLRowPicture(picture, "doc.text")
}

object DocumentUploadSheet {
    /** What the server takes while its answer is not here yet. No HEIC, as there. */
    val fallbackExtensions = listOf(".pdf", ".jpg", ".jpeg", ".png", ".webp", ".gif")

    /** One reason speaks for itself. Of a mixed result the ratio is said, not the first thing that broke. */
    fun message(outcome: DocumentImportOutcome): String {
        val first = outcome.failures.firstOrNull()
        return when {
            outcome.uploaded == 0 && first != null -> message(first)
            outcome.uploaded == 0 && outcome.unreadable > 0 -> localized("documents.upload.unreadable", outcome.unreadable)
            else -> localized("documents.upload.partial", outcome.uploaded, outcome.selected)
        }
    }

    fun message(error: DocumentOperationError): String = when (error) {
        is DocumentOperationError.Upload -> message(error.error)
        // The pages that own these two say them: the switch of the area and the sign-in.
        else -> localized("documents.error.generic")
    }

    fun message(error: DocumentUploadError): String = when (error) {
        is DocumentUploadError.FileTooLarge -> localized("documents.error.fileTooLarge", DocumentFormat.bytes(error.maxFileBytes))
        is DocumentUploadError.QuotaExceeded -> localized("documents.error.quotaExceeded", DocumentFormat.bytes(error.usedBytes), DocumentFormat.bytes(error.quotaBytes))
        DocumentUploadError.UnsupportedType -> localized("documents.error.unsupportedType")
        DocumentUploadError.RateLimited -> localized("documents.error.rateLimited")
        is DocumentUploadError.Generic -> localized("documents.error.generic")
    }
}

// inlined: photosPicker, fileImporter, fullScreenCover, handleFileImport, handlePhotos, handleScan, readFileDraft, uploadAll, show: DocumentIntake, above the lock
// inlined: allowedContentTypes: DocumentIntake.acceptedTypes
// omitted: DocumentScannerView: the camera of the phone takes the photo; a scanner that finds the edges comes with the Play services alone
// omitted: failedImport, onStored: a refusal waits in DocumentIntake; the exam of an imaging uploads by itself
// inlined: preselectedEpisodeId, preset: DocumentIntake.open
// inlined: documents_upload_scanerror: DocumentIntake
