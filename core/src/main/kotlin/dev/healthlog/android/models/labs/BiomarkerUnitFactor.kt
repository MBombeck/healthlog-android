package dev.healthlog.android.models.labs

import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.characterCount
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.util.Locale
import kotlinx.serialization.Serializable

/**
 * A further unit a marker takes readings in: one [unit] is [factor] of the
 * marker's own. The server converts and keeps what was sent; the app only
 * offers the unit and shows the factor. The whole set travels with a change of
 * the marker: what the list names stays or comes, the rest goes.
 */
@Serializable
data class BiomarkerUnitFactor(val unit: String, val factor: Double) {
    /** "1 mil/mm3 = 1,000 10³/µL", both units as a reader sees them. */
    fun line(markerUnit: String, locale: Locale = Locale.getDefault()): String = localized(
        "labs.units.factorLine %@ %@ %@",
        LabUnit.display(unit), RecordedNumber.significantDigitsText(factor, maximum = 8, locale = locale), LabUnit.display(markerUnit),
    )

    companion object {
        /** Beside the marker's own. */
        const val limit = 10
        const val maxUnitLength = 32
        const val maxFactor = 1e12

        /** Only where the server sends such units, and only for a marker with a unit a factor can point into. */
        fun editable(on: BiomarkerDTO?): Boolean = on?.units != null && !LabUnit.isNoUnit(on.unit)

        /** The units a reading can be entered in beside the marker's own. */
        fun offered(`for`: BiomarkerDTO?): List<BiomarkerUnitFactor> =
            if (`for` == null || LabUnit.isNoUnit(`for`.unit)) emptyList() else `for`.units.orEmpty()

        /** Above zero and at most 10^12, or null. */
        fun parseFactor(text: String): Double? = LocaleDecimalParser.parse(text)?.takeIf { it.isFinite() && it > 0 && it <= maxFactor }

        /** Null when it is empty or too long. */
        fun cleanUnit(text: String): String? =
            text.trimmingWhitespacesAndNewlines().takeIf { it.isNotEmpty() && it.characterCount <= maxUnitLength }

        /** Case and spaces aside. The server compares more generously and has the last word. */
        fun same(lhs: String, rhs: String): Boolean {
            val fold = { text: String -> text.filterNot { it.isWhitespace() }.lowercase(Locale.ROOT) }
            return fold(lhs) == fold(rhs)
        }

        /** Why [unit] cannot join [units], as the sentence the editor shows. Null when it can. */
        fun clash(unit: String, markerUnit: String, units: List<BiomarkerUnitFactor>): String? {
            val shown = LabUnit.display(unit)
            if (same(unit, markerUnit)) return localized("labs.units.sameAsMarker %@", shown)
            if (units.any { same(it.unit, unit) }) return localized("labs.units.duplicate %@", shown)
            return null
        }

        fun match(printed: String, `in`: List<BiomarkerUnitFactor>): BiomarkerUnitFactor? {
            val trimmed = printed.trimmingWhitespaces()
            if (trimmed.isEmpty()) return null
            return `in`.firstOrNull { same(it.unit, trimmed) }
        }

        /**
         * What to save. [original] is what the editor opened with, [edited] what
         * it holds now, [onto] what the server holds right before the save: a unit
         * added elsewhere meanwhile stays, one removed here goes, one added or
         * changed here wins.
         */
        fun applying(edited: List<BiomarkerUnitFactor>, from: List<BiomarkerUnitFactor>, onto: List<BiomarkerUnitFactor>): List<BiomarkerUnitFactor> {
            val removed = from.filter { kept -> edited.none { same(it.unit, kept.unit) } }
            val out = onto.filter { entry -> removed.none { same(it.unit, entry.unit) } }.toMutableList()
            for (entry in edited) {
                if (entry in from) continue
                val index = out.indexOfFirst { same(it.unit, entry.unit) }
                if (index >= 0) out[index] = entry else out += entry
            }
            return out.take(limit)
        }
    }
}
