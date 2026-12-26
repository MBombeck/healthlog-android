package dev.healthlog.android.screens.documents

import android.content.Context
import android.webkit.MimeTypeMap
import androidx.compose.foundation.layout.size
import dev.healthlog.android.designsystem.ShareLink
import dev.healthlog.android.models.documents.DocumentUploadDraft
import dev.healthlog.android.models.documents.DocumentUploadPreset
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.screens.imaging.PickedFile
import dev.healthlog.android.services.ReportFiles
import dev.healthlog.android.stores.DocumentsStore
import dev.healthlog.android.stores.ExportStore
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// MARK: - Out: the stored original as a shared file

/** The original of a stored document for another app or for a folder of the phone. */
object DocumentShareFile {
    /** The name the file goes out under: its own, with the extension of its type where the name has none that fits. */
    fun filename(stored: String?, mimeType: String): String {
        val name = stored?.ifEmpty { null } ?: "document"
        val wanted = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: return name
        val own = DocumentDropIntake.mimeType(name)
        return if (own == mimeType) name else "$name.$wanted"
    }

    /**
     * Reads the original and hands it to the share sheet of the system. [failed]
     * hears of a read that did not work. The copy goes with the other exports: after
     * a day, or with the sign-out.
     */
    suspend fun share(context: Context, document: InboundDocument, store: DocumentsStore, failed: () -> Unit) {
        try {
            val data = store.original(document.id).first
            val file = withContext(Dispatchers.IO) {
                ReportFiles.write(data, filename(document.filename, document.mimeType).replace('/', '-'), File(context.cacheDir, "exports/${ExportStore.documentsFolder}"))
            }
            ShareLink.file(context, file, document.mimeType)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            failed()
        }
    }
}

// MARK: - In: files of another app

/** How files that another app hands over become uploads. */
object DocumentDropIntake {
    sealed interface Form {
        /** A type the server stores: the bytes go up as they are. */
        data class Original(val mimeType: String) : Form

        /** A picture the server does not take (HEIC): it goes up as a JPEG, like one from the photo library. */
        data object Jpeg : Form
    }

    /** From the name of the file and the extensions the server takes. A provider may give a name without an extension; then [type] says it. */
    fun form(filename: String, acceptedExtensions: List<String>, type: String? = null): Form {
        val accepted = acceptedExtensions.map { it.removePrefix(".").lowercase(Locale.ROOT) }
        val named = mimeType(filename)
        // A PDF cannot be made anew: the server says itself if it takes none.
        if (named == pdf || named == null && type == pdf) return Form.Original(pdf)
        if (named != null) return if (fileExtension(filename) in accepted) Form.Original(named) else Form.Jpeg
        val extension = type?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        return if (extension != null && extension in accepted) Form.Original(type) else Form.Jpeg
    }

    /** The name of a picture that was made anew. */
    fun jpegName(filename: String): String = fileStem(filename).ifEmpty { "photo" } + ".jpg"

    /** The uploads, and how many of the files could not be read. */
    internal suspend fun drafts(
        files: List<PickedFile>,
        acceptedExtensions: List<String>,
        episodeId: String?,
        preset: DocumentUploadPreset = DocumentUploadPreset.vault,
    ): Pair<List<DocumentUploadDraft>, Int> {
        val drafts = files.mapNotNull { draft(it, acceptedExtensions, episodeId, preset) }
        return drafts to files.size - drafts.size
    }

    private suspend fun draft(file: PickedFile, acceptedExtensions: List<String>, episodeId: String?, preset: DocumentUploadPreset): DocumentUploadDraft? {
        val data = file.read() ?: return null
        val episodeIds = listOfNotNull(episodeId)
        return when (val form = form(file.name, acceptedExtensions, file.mimeType)) {
            is Form.Original -> preset.draft(data, file.name, form.mimeType, episodeIds)
            Form.Jpeg -> DocumentImageEncoder.jpeg(data)?.let { preset.draft(it, jpegName(file.name), "image/jpeg", episodeIds) }
        }
    }

    internal fun mimeType(filename: String): String? = MimeTypeMap.getSingleton().getMimeTypeFromExtension(fileExtension(filename))

    private fun fileExtension(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    private fun fileStem(name: String): String = if (name.lastIndexOf('.') >= 0) name.substringBeforeLast('.') else name

    const val pdf = "application/pdf"
}

// inlined: DroppedDocument: PickedFile, whose bytes are read when it goes out
// inlined: DataRepresentation, Transferable, namedTypes, original, load, bytes: DocumentShareFile.share, a file and its type
// inlined: transferRepresentation: DocumentShareFile.share
