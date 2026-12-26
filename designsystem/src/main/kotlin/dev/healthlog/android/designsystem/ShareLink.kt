package dev.healthlog.android.designsystem

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** `ShareLink(item:)`: the share sheet of the system, for a text or for a file of the app. */
object ShareLink {
    fun text(context: Context, text: String) =
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))

    /** The other app gets the right to read this one file and nothing else. [type] where the name does not say it. */
    fun file(context: Context, file: File, type: String = mimeType(file.name)) = files(context, listOf(file), type)

    /** Several go out in one message. */
    fun files(context: Context, files: List<File>, singleType: String? = null) {
        val uris = files.map { FileProvider.getUriForFile(context, "${context.packageName}.files", it) }
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).setType(singleType ?: mimeType(files[0].name)).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The preview of the chooser reads the files too, and it takes the right from the clip.
        send.clipData = ClipData.newRawUri(files.firstOrNull()?.name, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        context.startActivity(Intent.createChooser(send, null))
    }

    internal fun mimeType(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "json" -> "application/json"
        "csv" -> "text/csv"
        "png" -> "image/png"
        "pdf" -> "application/pdf"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }
}
