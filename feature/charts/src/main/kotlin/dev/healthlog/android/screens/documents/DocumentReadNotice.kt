package dev.healthlog.android.screens.documents

import androidx.compose.ui.semantics.error
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.repositories.isOutputLimit
import dev.healthlog.android.repositories.isReaderBusy
import dev.healthlog.android.util.localized

/**
 * Why the server read nothing from a document, in one calm sentence where the
 * spinner would stand. None of these passes by waiting on this page.
 */
enum class DocumentReadNotice {
    readerBusy,

    /** The read was cut off before a single value was complete. */
    outputLimit,

    /** Too large or too complex. The server does not try it again, and neither does the app. */
    tooLarge,

    /** The server could not make out the text of this scan. */
    ocrFailed,
    ;

    val message: String
        get() = when (this) {
            readerBusy -> localized("documents.read.readerBusy")
            outputLimit -> localized("documents.read.outputLimit")
            tooLarge -> localized("documents.read.tooLarge")
            ocrFailed -> localized("documents.read.ocrFailed")
        }

    companion object {
        /** Null for every other failure: those stay quiet. */
        fun from(error: Throwable): DocumentReadNotice? = when {
            DocumentsRepository.isReaderBusy(error) -> readerBusy
            DocumentsRepository.isOutputLimit(error) -> outputLimit
            else -> null
        }
    }
}
