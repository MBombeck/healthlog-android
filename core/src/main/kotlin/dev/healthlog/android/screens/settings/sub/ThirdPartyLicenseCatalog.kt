package dev.healthlog.android.screens.settings.sub

import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** A library in the app, and what its licence asks to be told. */
@Serializable
data class ThirdPartyLicense(
    val identity: String,
    val name: String,
    val version: String,
    val license: String,
    val source: String,
    /** The asset with the wording. Fifteen libraries share one, so it is not in the list itself as on iOS. */
    val text: String,
    val notice: String? = null,
) {
    companion object {
        /** A licence is broken at 72 characters. On a phone every line would break twice, so the lines of a paragraph are joined. The files begin and end with empty lines, the texts of iOS do not. */
        fun reflowed(text: String): String {
            val lines = mutableListOf<String>()
            for (raw in text.split('\n')) {
                val line = raw.trim()
                val last = lines.lastOrNull()
                if (!last.isNullOrEmpty() && line.isNotEmpty() && !isRule(last) && !isRule(line) && !startsOwnLine(line)) {
                    lines[lines.lastIndex] = "$last $line"
                } else {
                    lines += if (startsOwnLine(line)) raw else line
                }
            }
            return lines.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }.joinToString("\n")
        }

        private fun isRule(text: String): Boolean {
            val line = text.trim()
            return line.isNotEmpty() && line.first() in "=-*_#~" && line.all { it == line.first() }
        }

        private fun startsOwnLine(line: String): Boolean =
            line.startsWith("Copyright") || line.startsWith("(c)") || line.startsWith("(C)") || (line.isNotEmpty() && line.first() in "-*•") || numbered.containsMatchIn(line)

        private val numbered = Regex("""^(\d+[.)]|\([0-9A-Za-z]{1,4}\))\s""")
    }
}

object ThirdPartyLicenseCatalog {
    /** Written by `port/licenses.py` from the libraries the app is built with. */
    const val resourceName = "third_party_licenses.json"

    @Serializable
    private class File(val packages: List<ThirdPartyLicense>)

    fun decode(data: ByteArray): List<ThirdPartyLicense> = tryOrNull { decodeJSON<File>(data) }?.packages.orEmpty()
}

object HealthLogAppLicense {
    const val requiredNotice = "Required Notice: Copyright (c) 2026 MBombeck"
    const val licenseURL = "https://polyformproject.org/licenses/noncommercial/1.0.0"
    const val sourceCodeURL = "https://github.com/MBombeck/healthlog-android"
}

// inlined: sourceURL, id: source, identity
// inlined: load, all: the page reads the asset, :core has none
