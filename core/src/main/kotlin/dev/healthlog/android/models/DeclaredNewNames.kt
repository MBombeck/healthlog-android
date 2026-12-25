package dev.healthlog.android.models

import dev.healthlog.android.util.localized
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/**
 * **What stands for a name the server sent.** The app's own word where it has
 * one, in the app's language, else the server's `label`, else nothing: the
 * caller leaves the row out. The raw word is never shown.
 *
 * Only a row the server worked out may be left out. What the person entered or
 * picked always stays on screen: without a name it reads as [readable].
 */
object ServerName {
    fun shown(own: String?, label: String?): String? = own?.ifEmpty { null } ?: label?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }

    /** The key itself as words ("mood.tag.night_shift", "Night shift"), for what the person entered and nobody has named yet. */
    fun readable(key: String): String {
        val last = key.splitOmittingEmpty('.').lastOrNull() ?: key
        val words = last.replace('_', ' ').trim()
        if (words.isEmpty()) return localized("Unknown")
        val calm = if (words == words.uppercase()) words.lowercase() else words
        return calm.replaceFirstChar { it.uppercase() }
    }
}
// omitted: DeclaredNewNames, declare, readValue, readable of the keys: the line every read carries comes with the shared code that sends it
// omitted: measurement, catalog: the pages that show such names ask for them
