package dev.healthlog.android.screens.documents

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.documents.DocumentServingClass
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.repositories.index
import dev.healthlog.android.services.AvatarImageProcessor
import dev.healthlog.android.stores.DocumentsStore
import dev.healthlog.android.stores.delete
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.tryOrNull
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The document itself: its pages, its picture, or one row that says why there is neither. */
@Composable
fun DocumentPreviewView(store: DocumentsStore, document: InboundDocument) {
    var phase by remember(document.id) { mutableStateOf<DocumentPreviewView.Phase>(DocumentPreviewView.Phase.Loading) }
    LaunchedEffect(document.id) { phase = DocumentPreviewView.load(store, document) }
    when (val shown = phase) {
        DocumentPreviewView.Phase.Loading -> {
            val spoken = localizedString("documents.detail.previewLoading")
            Box(
                Modifier.fillMaxWidth().height(200.dp).background(HLSurface.secondary, RoundedRectangle(HLRadius.md)).clearAndSetSemantics { contentDescription = spoken }, Alignment.Center,
            ) { ProgressView() }
        }
        is DocumentPreviewView.Phase.Pdf -> PdfPages(shown.pages)
        is DocumentPreviewView.Phase.Picture -> androidx.compose.foundation.Image(
            shown.image, localizedString("documents.detail.previewImage"),
            Modifier.fillMaxWidth().heightIn(max = DocumentPreviewView.baseHeight).testTag("documents.detail.preview.image").wrapContentWidth().clip(RoundedRectangle(HLRadius.md)),
            contentScale = ContentScale.Fit,
        )
        DocumentPreviewView.Phase.Attachment -> FileCard(document, localizedString("documents.detail.previewUnavailable", DocumentFormat.bytes(document.byteSize)))
        DocumentPreviewView.Phase.Failed -> FileCard(document, HLRowDetail.joined(listOf(localizedString("documents.detail.previewFailed"), DocumentFormat.bytes(document.byteSize))).orEmpty())
    }
}

object DocumentPreviewView {
    /** The height of a PDF, and the most a picture gets. */
    val baseHeight: Dp = 420.dp

    sealed interface Phase {
        data object Loading : Phase
        class Pdf(val pages: DocumentPdfPages) : Phase
        class Picture(val image: ImageBitmap) : Phase

        /** Not to be shown inside the app. */
        data object Attachment : Phase
        data object Failed : Phase
    }

    /** What the server says about the file decides, never a guess at its type. */
    suspend fun load(store: DocumentsStore, document: InboundDocument): Phase {
        if (document.servingClass != DocumentServingClass.`inline`) return Phase.Attachment
        return try {
            val data = store.original(document.id).first
            withContext(Dispatchers.Default) {
                if (document.mimeType.endsWith("/pdf")) DocumentPdfPages.of(data)?.let { Phase.Pdf(it) } else AvatarImageProcessor.decode(data, maxDimension = 2048)?.let { Phase.Picture(it.asImageBitmap()) }
            } ?: Phase.Failed
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            Phase.Failed
        }
    }
}

/** The file by its name, and why there is no picture of it. The symbol stands for the file, not for its kind. */
@Composable
private fun FileCard(document: InboundDocument, reason: String) = HLCard(modifier = Modifier.testTag("documents.detail.preview.none"), layout = HLCardLayout.rows) {
    HLRow(document.filename ?: localizedString("documents.card.untitled"), detail = reason, leading = { HLRowGlyph("doc.text") })
}

/**
 * The pages of a PDF, drawn by the phone. Its reader wants a file: that
 * one has left the folder as soon as it is open.
 */
class DocumentPdfPages private constructor(private val renderer: PdfRenderer, val sizes: List<Size>) {
    /** Waits for a page that is being drawn. */
    fun close() {
        Task { turn.withLock { renderer.close() } }
    }

    private val turn = Mutex()

    /** One page at a time, in the width it stands in. */
    suspend fun draw(index: Int, width: Int): ImageBitmap? = turn.withLock {
        withContext(Dispatchers.Default) {
            tryOrNull {
                renderer.openPage(index).use { page ->
                    val height = (width.toLong() * page.height / page.width).toInt().coerceIn(1, maxPixels)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    // Paper is white in the dark too.
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap.asImageBitmap()
                }
            }
        }
    }

    companion object {
        private const val maxPixels = 8192

        /** Null for bytes that are no readable PDF: they would leave an empty plate. */
        fun of(data: ByteArray): DocumentPdfPages? = tryOrNull {
            val file = File.createTempFile("document", ".pdf")
            val handle = try {
                file.writeBytes(data)
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            } finally {
                file.delete()
            }
            val renderer = PdfRenderer(handle)
            val sizes = List(renderer.pageCount) { index -> renderer.openPage(index).use { Size(it.width.toFloat(), it.height.toFloat()) } }
            if (sizes.isEmpty()) null else DocumentPdfPages(renderer, sizes)
        }
    }
}

/** The pages one under the other in a window of their own height, as wide as it. Two fingers make them larger. */
@Composable
private fun PdfPages(pages: DocumentPdfPages) {
    DisposableEffect(pages) { onDispose(pages::close) }
    val spoken = localizedString("documents.detail.previewImage")
    var zoom by remember { mutableFloatStateOf(1f) }
    val sideways = rememberScrollState()
    val pinch = rememberTransformableState { _, change, _, _ -> zoom = (zoom * change).coerceIn(1f, 4f) }
    BoxWithConstraints(Modifier.fillMaxWidth().height(DocumentPreviewView.baseHeight).clip(RoundedRectangle(HLRadius.md)).background(HLSurface.secondary)) {
        val width = maxWidth * zoom
        LazyColumn(
            Modifier.fillMaxSize().transformable(pinch, canPan = { false }).horizontalScroll(sideways).testTag("documents.detail.preview.pdf").semantics { contentDescription = spoken },
            verticalArrangement = Arrangement.spacedBy(HLSpace.sm),
        ) {
            itemsIndexed(pages.sizes) { index, size -> PdfPage(pages, index, width, size) }
        }
    }
}

@Composable
private fun PdfPage(pages: DocumentPdfPages, index: Int, width: Dp, size: Size) {
    val pixels = with(LocalDensity.current) { width.roundToPx() }.coerceAtLeast(1)
    var picture by remember(pages, index) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(pages, index, pixels) { picture = pages.draw(index, pixels) ?: picture }
    val place = Modifier.width(width).aspectRatio(size.width / size.height).background(Color.White)
    picture?.let { androidx.compose.foundation.Image(it, null, place, contentScale = ContentScale.FillBounds) } ?: Box(place)
}

// omitted: followsPageHeight, pageShare: the page beside the list of an iPad
// inlined: PDFKitView, isReadablePDF, pdfView: DocumentPdfPages
// inlined: loadingBox, imageView, attachmentBox, failedBox: DocumentPreviewView
// inlined: makeUIView, updateUIView: DocumentPdfPages
