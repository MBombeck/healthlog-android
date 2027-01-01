package dev.healthlog.android.screens.documents

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowPicture
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.stores.DocumentsStore
import dev.healthlog.android.stores.thumbnail

/**
 * The leading edge of a document's row, wherever documents are listed: the
 * picture of its first page, or the symbol of its kind until that is there and
 * where there is none.
 */
@Composable
fun DocumentRowSymbol(document: InboundDocument, store: DocumentsStore) {
    var picture by remember(document.id) { mutableStateOf(store.thumbnails.image(document.id)) }
    LaunchedEffect(document.id, document.hasThumbnail) { if (picture == null) store.thumbnail(document)?.let { picture = it } }
    val shown = picture
    val symbol = DocumentKindMeta.icon(document.kind)
    if (shown != null || document.hasThumbnail) HLRowPicture(remember(shown) { shown?.asImageBitmap() }, symbol) else HLRowGlyph(symbol)
}
