package dev.healthlog.android.screens.documents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonPair
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.repositories.DocumentListFilter
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.documentsStore
import dev.healthlog.android.stores.upload
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.tryOrNull
import java.util.Locale

object EpisodeDocumentsCard {
    const val previewLimit = 5
}

/** The documents of a condition on its page, with the ways to add one. Nothing where the vault is off. */
@Composable
fun EpisodeDocumentsCard(container: AppContainer, episodeId: String, open: (Any) -> Unit) {
    if (!container.moduleGate.isEnabled(ModuleKey.inboundDocuments)) return
    val intake = documentIntake(container)
    var documents: List<InboundDocument> by remember(episodeId) { mutableStateOf(emptyList()) }
    var isLoading by remember(episodeId) { mutableStateOf(true) }
    var showsLinkPicker by remember { mutableStateOf(false) }
    var showsUpload by remember { mutableStateOf(false) }
    val load = suspend {
        // A read that fails leaves the ways to add one.
        tryOrNull { container.bodyData.documentsRepo.list(filter = DocumentListFilter(episodeId = episodeId), limit = 50).documents }?.let { documents = it }
        isLoading = false
    }
    LaunchedEffect(episodeId, intake.completed) { load() }
    Column(Modifier.fillMaxWidth().testTag("documents.episodeCard"), Arrangement.spacedBy(HLSpace.xs)) {
        HLCard(
            localizedString("documents.episodeCard.title"),
            trailing = if (documents.isEmpty()) null else ({ Text(LocaleFormats.current.number(documents.size.toDouble(), 0, 0, Locale.getDefault()), font = Font.hlCaption.monospacedDigit(), foregroundStyle = HLText.secondary) }),
        ) {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
                if (isLoading) {
                    ProgressView(controlSize = ControlSize.small)
                } else {
                    Column {
                        for (document in documents.take(EpisodeDocumentsCard.previewLimit)) {
                            key(document.id) { HlRowLink({ open(DocumentRoute(document)) }, Modifier.testTag("documents.episodeCard.row")) { DocumentCardRow(document, container.documentsStore) } }
                        }
                    }
                }
                Actions(documents.isEmpty(), upload = { showsUpload = true }, link = { showsLinkPicker = true })
            }
        }
        if (documents.size > EpisodeDocumentsCard.previewLimit) {
            HLLinkButton(localizedString("documents.episodeCard.viewAll"), Modifier.testTag("documents.episodeCard.viewAll"), systemImage = "chevron.right") { open(EpisodeDocumentsRoute(episodeId)) }
        }
    }
    Sheet(showsLinkPicker, { showsLinkPicker = false }) { DocumentLinkPickerSheet(container, episodeId) { Task { load() } } }
    // A photo for this condition that waits for its word, also after the lock had taken the sheet away.
    val waits = intake.wantsSheet && !intake.isUploading && intake.target.episodeId == episodeId
    Sheet(showsUpload || waits, { showsUpload = false }) { DocumentUploadSheet(container, DocumentIntake.Target(episodeId), intake) }
}

/** An empty card says it with its one action. */
@Composable
private fun Actions(isEmpty: Boolean, upload: () -> Unit, link: () -> Unit) {
    val uploadButton = @Composable {
        HLButton(localizedString("documents.episodeCard.upload"), Modifier.testTag("documents.episodeCard.upload"), systemImage = "arrow.up.doc", variant = HLButton.Variant.secondary, action = upload)
    }
    if (isEmpty) return uploadButton()
    HLButtonPair(primary = uploadButton, secondary = {
        HLButton(localizedString("documents.episodeCard.link"), Modifier.testTag("documents.episodeCard.link"), systemImage = "link", variant = HLButton.Variant.secondary, action = link)
    })
}

// inlined: totalHint: the list knows how many it holds
// inlined: DocumentsScreen, DocumentDetailScreen: MoreRoute, the stack belongs to the shell
