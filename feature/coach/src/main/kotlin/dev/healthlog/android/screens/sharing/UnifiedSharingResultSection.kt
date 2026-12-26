package dev.healthlog.android.screens.sharing

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.ShareLink
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.stores.ShareLinkStore
import dev.healthlog.android.stores.UnifiedSharingStore
import dev.healthlog.android.util.tryOrNull
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the page says once the button was tapped, the same for all four forms. A new link shows its secret here, once. */
@Composable
internal fun UnifiedSharingResultSection(store: UnifiedSharingStore, linkStore: ShareLinkStore, baseURL: String?) {
    (store.outcome as? UnifiedSharingStore.Outcome.Failed)?.let {
        Text(it.message, HLTextRole.note, Modifier.testTag("sharing.unified.error"), status = HLColor.statusBad)
    }
    // An empty bundle is an answer that needs a hint, no error and no file.
    store.emptyBundleHasSelection?.let { hasSelection ->
        Caption(
            localizedString(
                if (hasSelection) "Your saved report selection returned no data, so the server bundle is empty."
                else "The server bundle follows the selection you save in the doctor report. Save one there first, then generate again.",
            ),
            Modifier.testTag("sharing.unified.emptyBundle"),
        )
    }
    if (store.outcome != UnifiedSharingStore.Outcome.Produced) return
    if (store.didMintLink) ShareLinkTokenPanel(linkStore, baseURL) else if (store.artifacts.isNotEmpty()) ArtifactResult(store)
}

/** The report before it leaves the phone, the names of the files, and the way out. */
@Composable
private fun ArtifactResult(store: UnifiedSharingStore) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
    val context = LocalContext.current
    store.artifacts.firstOrNull { it.extension == "pdf" }?.takeIf { store.outputForm == UnifiedSharingStore.OutputForm.pdf }?.let { PDFInlinePreview(it) }
    for (file in store.artifacts) Text(file.name, font = HLTextRole.footnote.font, foregroundStyle = HLTextRole.footnote.color, lineLimit = 1, truncationMode = TextOverflow.MiddleEllipsis)
    HLButton(localizedString("sharing.unified.result.share"), Modifier.testTag("sharing.unified.result.share"), systemImage = HLTabHeaderAction.shareSymbol) {
        ShareLink.files(context, store.artifacts)
    }
}

/** The pages of the report one below the other. */
@Composable
private fun PDFInlinePreview(file: File) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val width = constraints.maxWidth
    val pages by produceState(emptyList<ImageBitmap>(), file, width) { value = PDFInlinePreview.pages(file, width) }
    val spoken = file.name
    LazyColumn(
        Modifier.fillMaxWidth().height(PDFInlinePreview.height).clip(RoundedRectangle(HLRadius.md)).background(Color.White).testTag("sharing.unified.preview")
            .semantics { contentDescription = spoken },
    ) {
        items(pages) { Image(it, null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth) }
    }
}

internal object PDFInlinePreview {
    val height = 280.dp

    /** The first pages are enough to see that it is the right report. */
    private const val pageLimit = 5

    suspend fun pages(file: File, width: Int): List<ImageBitmap> = withContext(Dispatchers.IO) {
        tryOrNull {
            PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { document ->
                (0 until minOf(document.pageCount, pageLimit)).map { index ->
                    document.openPage(index).use { page ->
                        val picture = Bitmap.createBitmap(width, maxOf(1, page.height * width / page.width), Bitmap.Config.ARGB_8888)
                        picture.eraseColor(android.graphics.Color.WHITE)
                        page.render(picture, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        picture.asImageBitmap()
                    }
                }
            }
        }.orEmpty()
    }
}

// inlined: outcomeBody, artifactResult, columnWidth: the parts above
// omitted: previewHeight, regularPreviewMinimum, maximumPreviewHeight: a wide window, the phone has the one height
// inlined: compactPreviewHeight: PDFInlinePreview.height
// inlined: HLButtonLabel, hlPressable: HLButton
// inlined: font hlCaption 0 of 2: Caption and the text role footnote, which is that font
