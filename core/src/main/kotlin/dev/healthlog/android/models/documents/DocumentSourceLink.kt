package dev.healthlog.android.models.documents

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.hostName
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.url
import java.util.Locale

/** The archive a document came from, and where it lies there. */
data class DocumentSourceLink(val archive: Archive, val url: URL) {
    enum class Archive(override val rawValue: String) : RawRepresentable {
        paperless("PAPERLESS"),
        papra("PAPRA"),
        ;

        /** The name of the product, in every language. */
        val displayName: String
            get() = when (this) {
                paperless -> "Paperless-ngx"
                papra -> "Papra"
            }
    }

    companion object {
        /** Only one of the two archives, and only a web page. Nothing else ever opens from here. */
        fun of(system: String?, url: String?): DocumentSourceLink? {
            val archive = system?.uppercase(Locale.ROOT)?.let { Archive.entries.fromRawValue(it) } ?: return null
            val address = url?.let { url(string = it.trimmingWhitespacesAndNewlines()) } ?: return null
            if (address.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https") || address.hostName == null) return null
            return DocumentSourceLink(archive, address)
        }
    }
}
