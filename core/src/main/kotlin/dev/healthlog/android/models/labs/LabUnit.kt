package dev.healthlog.android.models.labs

import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import java.util.Locale

/**
 * A lab value without a unit, a ratio such as INR, carries the unity "1". It is
 * never printed: after a number nothing follows, and where the unit stands
 * alone the app says "No unit". An empty unit stays empty; only the switch next
 * to the field makes a "1" of it.
 */
object LabUnit {
    /** The wire value for "no unit". */
    const val unity = "1"

    /** The first server that takes the unity. */
    const val noUnitMinimumServerVersion = "1.46.6"

    fun isUnity(unit: String?): Boolean = unit?.trimmingWhitespaces() == unity

    /** What is printed after a number, null when nothing is. */
    fun suffix(unit: String?): String? = display(unit).ifEmpty { null }

    private const val superscriptDigits = "⁰¹²³⁴⁵⁶⁷⁸⁹"
    private val power = Regex("\\^(-?[0-9]+)")

    /** As a reader sees it: "10^6/µL" is "10⁶/µL". Only for the eye; what is sent, stored and compared keeps the caret. */
    fun display(unit: String?): String {
        val trimmed = unit?.trimmingWhitespaces()
        if (trimmed == null || trimmed == unity) return ""
        return power.replace(trimmed) { match ->
            match.groupValues[1].map { if (it == '-') '⁻' else superscriptDigits[it - '0'] }.joinToString("")
        }
    }

    fun appending(unit: String?, to: String): String = suffix(unit)?.let { "$to $it" } ?: to

    /** The unit where it stands by itself. Null for an empty one. */
    fun standalone(unit: String?): String? = if (isUnity(unit)) localized("labs.unit.none") else suffix(unit)

    /** What the field sends. An empty one never turns into the unity. */
    fun wire(typed: String, noUnit: Boolean): String? = if (noUnit) unity else typed.trimmingWhitespaces().ifEmpty { null }

    /** Also when the value being changed has no unit already. */
    fun offersNoUnit(current: String? = null, defaults: UserDefaults = UserDefaults.standard): Boolean =
        isUnity(current) || KnownServerVersion.isAtLeast(noUnitMinimumServerVersion, defaults = defaults)

    /**
     * Two spellings of one unit, as the server reads them: spaces, the micro sign
     * and the case of the litre aside ("mg/dl" is "mg/dL"). Any other case
     * counts: "mIU/L" is not "MIU/L", and "g/L" is not the "G/L" of a blood count.
     */
    fun sameSpelling(lhs: String, rhs: String): Boolean {
        fun fold(unit: String): String = unit.filterNot { it.isWhitespace() }.replace('\u03BC', '\u00B5')
            .replace(perLitre) { "/${it.groupValues[1].lowercase(Locale.ROOT)}L" }
        return fold(lhs) == fold(rhs)
    }

    private val perLitre = Regex("/([dDmM\u00B5]?)[lL]$")

    // MARK: The unit of a marker

    /** The first server where a marker made from a result in words can take a unit later. */
    const val emptyMarkerUnitMinimumServerVersion = "1.47.7"

    /** [unit] as the one the bounds or factors of a marker were typed in, for a server that asks. Null where there is none to name. */
    fun ofNumbers(unit: String): String? = unit.takeIf { !isNoUnit(it) && ServerFeatureKeys.isOpen(ServerFeatureKey.labMarkerUnitChange) }

    /** None chosen yet, or the unity. */
    fun isNoUnit(unit: String?): Boolean = unit?.trimmingWhitespaces().orEmpty().let { it.isEmpty() || it == unity }

    fun sameMarkerUnit(lhs: String?, rhs: String?): Boolean {
        if (isNoUnit(lhs) && isNoUnit(rhs)) return true
        return lhs?.trimmingWhitespaces() == rhs?.trimmingWhitespaces()
    }

    /** Null, so the key is left out, unless the unit really changes. */
    fun markerPatchUnit(stored: String, edited: String?): String? = edited?.takeUnless { sameMarkerUnit(stored, it) }

    /** An empty unit is held on an older or an unknown server, which refuses every change of it. */
    fun markerUnitEditable(stored: String?, defaults: UserDefaults = UserDefaults.standard): Boolean {
        if (stored == null || stored.trimmingWhitespaces().isNotEmpty()) return true
        return KnownServerVersion.isAtLeast(emptyMarkerUnitMinimumServerVersion, defaults = defaults)
    }

    /** Only a real unit is locked by its numbers. */
    fun markerUnitLocks(stored: String?): Boolean = stored != null && !isNoUnit(stored)

    /** Where a reading came from. */
    fun sourceName(raw: String): String = when (raw.uppercase(Locale.ROOT)) {
        "MANUAL" -> localized("labs.source.manual")
        "OCR" -> localized("labs.source.report")
        "DOCUMENT" -> localized("labs.source.document")
        "IMPORT", "FHIR" -> localized("labs.source.import")
        else -> localized("labs.source.other")
    }
}
