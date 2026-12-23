package dev.healthlog.android.models

import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.safeServerInt
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/** How many units of the stock one dose takes: a fraction of a tablet, a whole number, or whatever else the server holds. */
sealed interface MedicationUnitsPerDose {
    data class Fraction(val value: Double) : MedicationUnitsPerDose

    data class Whole(val value: Int) : MedicationUnitsPerDose

    /** Kept exactly as sent (1.5, 0.8), so a save that does not touch the field never rounds it. */
    data class Other(val value: Double) : MedicationUnitsPerDose

    val id: Double
        get() = decimalValue

    val decimalValue: Double
        get() = when (this) {
            is Fraction -> value
            is Whole -> value.toDouble()
            is Other -> value
        }

    val label: String
        get() = when (this) {
            is Fraction -> when (value) {
                0.25 -> "¼"
                0.3333 -> "⅓"
                0.5 -> "½"
                0.6667 -> "⅔"
                0.75 -> "¾"
                else -> String.format(Locale.ROOT, "%.2f", value)
            }
            is Whole -> value.toString()
            is Other -> mixedLabel(value)
        }

    companion object {
        /** The decimals the server knows, thirds included. */
        val fractions: List<Double> = listOf(0.25, 0.3333, 0.5, 0.6667, 0.75)
        const val wholeMax = 100

        /** What the picker lists; more is valid and gets a row of its own. */
        const val pickerWholeMax = 10

        /** Beyond the server's column. */
        const val otherCeiling = 1_000_000.0

        /** The first server that takes a whole number with a half. */
        const val combinedMinimumServerVersion = "1.39.1"

        val allCases: List<MedicationUnitsPerDose>
            get() = fractions.map { Fraction(it) } + (1..pickerWholeMax).map { Whole(it) }

        fun pickerOptions(offeringHalves: Boolean): List<MedicationUnitsPerDose> {
            if (!offeringHalves) return allCases
            return fractions.map { Fraction(it) } + (1..pickerWholeMax).flatMap { whole ->
                if (whole < pickerWholeMax) listOf(Whole(whole), Other(whole + 0.5)) else listOf(Whole(whole))
            }
        }

        /** The way back from the server's number. Only one no column can hold becomes a single unit. */
        fun from(decimal: Double): MedicationUnitsPerDose {
            fractions.firstOrNull { abs(it - decimal) < 0.0005 }?.let { return Fraction(it) }
            val rounded = safeServerInt(decimal)
            if (rounded != null && rounded.toDouble() == decimal && rounded in 1..wholeMax) return Whole(rounded.toInt())
            if (decimal.isFinite() && decimal > 0 && decimal < otherCeiling) return Other(decimal)
            return Whole(1)
        }

        /** 1.5 is "1½", 0.8 a plain number with up to four places. */
        internal fun mixedLabel(value: Double): String {
            val whole = floor(value)
            val remainder = value - whole
            val fraction = fractions.firstOrNull { abs(it - remainder) < 0.0005 }
            if (whole >= 1 && fraction != null) return whole.rounded().toLong().toString() + Fraction(fraction).label
            return HLNumberFormat.decimalMaximumFractionDigits(value, maximumFractionDigits = 4)
        }
    }
}
/** The last `GET /api/version` decides. Unknown means no. */
fun MedicationUnitsPerDose.Companion.serverTakesHalves(defaults: UserDefaults = UserDefaults.standard): Boolean =
    KnownServerVersion.isAtLeast(MedicationUnitsPerDose.combinedMinimumServerVersion, defaults = defaults)
