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
    fun file(context: Context, file: File, type: String = mimeType(file.name)) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType(type)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The preview of the chooser reads the file too, and it takes the right from the clip.
        send.clipData = ClipData.newRawUri(file.name, uri)
        context.startActivity(Intent.createChooser(send, null))
    }

    internal fun mimeType(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "json" -> "application/json"
        "csv" -> "text/csv"
        "png" -> "image/png"
        else -> "application/octet-stream"
    }
}
