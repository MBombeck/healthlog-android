package dev.healthlog.android.util

import java.security.MessageDigest

/**
 * `String(localized:)` for the modules without Android resources.
 *
 * The call keeps the key of the iOS string catalogue, format specifiers
 * included: `String(localized: "error.detail.network \(detail)")` becomes
 * `localized("error.detail.network %@", detail)`. Screens use
 * `stringResource(R.string.…)` instead; both reach the same resource.
 */
fun localized(key: String, vararg arguments: Any): String = Localized.catalogue.string(key, arguments.toList())

fun interface StringCatalogue {
    fun string(key: String, arguments: List<Any>): String
}

object Localized {
    /** The app replaces this with its resources at start. Without them the key itself is the text, as on iOS. */
    @Volatile
    var catalogue: StringCatalogue = StringCatalogue(::fillIn)

    private val specifier = Regex("%(?:(\\d+)\\$)?(?:lld|ld|d|@|(?:\\.\\d+)?l?f)")
    private val dotted = Regex("[a-z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+")

    private fun fillIn(key: String, arguments: List<Any>): String {
        var next = 0
        return specifier.replace(key) { match ->
            val position = match.groupValues[1].toIntOrNull()?.minus(1) ?: next++
            arguments.getOrNull(position)?.toString() ?: match.value
        }
    }

    /** The Android resource name of a catalogue key. Same rule as `port/portmap.py string-name`. */
    fun resourceName(key: String): String {
        if (dotted.matches(key)) return key.replace('.', '_').lowercase()
        val words = key.replace(Regex("%(\\d+\\$)?[a-zA-Z@]+"), " ").lowercase()
        val slug = words.replace(Regex("[^a-z0-9]+"), "_").trim('_').take(40).trim('_')
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return "t_${slug}_${"%02x%02x".format(hash[0], hash[1])}".replace("__", "_")
    }
}
