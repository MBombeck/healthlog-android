package dev.healthlog.android.designsystem

import android.annotation.SuppressLint
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized
import dev.healthlog.android.util.StringCatalogue
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * `Text("med.history.dueCount \(count)")`: a text of the iOS catalogue by its
 * key, with the values it takes. Counts are written the way the language
 * groups digits and choose the plural form; `stringResource` does neither, so
 * it is only for texts without values.
 */
@Composable
@ReadOnlyComposable
fun localizedString(key: String, vararg arguments: Any): String {
    // Read, so a change of the language reaches the text.
    LocalConfiguration.current
    return LocalResources.current.localized(key, arguments.toList())
}

/** The texts for `localized(…)` in `:core` and `:data`. The app installs it at its start. */
class ResourceCatalogue(private val resources: () -> Resources) : StringCatalogue {
    override fun string(key: String, arguments: List<Any>): String = resources().localized(key, arguments)
}

/** A key without a text is its own text, as on iOS. port/strings.py finds those before they ship. */
internal fun Resources.localized(key: String, arguments: List<Any>): String {
    val name = Localized.resourceName(key)
    val locale = configuration.locales[0]
    val written = arguments.map { it.written(locale) }
    val counting = localizedPlurals[name]
    if (counting != null && counting.size == 1) {
        val form = identifier(name, "plurals")
        return if (form == 0) key else getQuantityString(form, arguments.count(counting[0]), *written.toTypedArray())
    }
    val text = identifier(name, "string")
    if (text == 0) return key
    if (counting == null) return if (arguments.isEmpty()) getString(text) else getString(text, *written.toTypedArray())
    // Two counts in one sentence, each in its own form.
    val parts = written.toMutableList()
    for (position in counting) {
        parts[position - 1] = getQuantityString(identifier("${name}_$position", "plurals"), arguments.count(position), *written.toTypedArray())
    }
    return getString(text, *parts.toTypedArray())
}

private fun List<Any>.count(position: Int): Int = (getOrNull(position - 1) as? Number)?.toInt() ?: 0

private fun Any.written(locale: Locale): Any =
    if (this is Int || this is Long) LocaleFormats.current.number((this as Number).toDouble(), 0, 0, locale) else this

private val identifiers = ConcurrentHashMap<String, Int>()

/** The names are computed from the keys, so there is no constant to use. res/raw/keep.xml keeps the texts in the app. */
@SuppressLint("DiscouragedApi")
private fun Resources.identifier(name: String, type: String): Int = identifiers.getOrPut("$type/$name") {
    getIdentifier(name, type, getResourcePackageName(R.raw.hl_symbols))
}
