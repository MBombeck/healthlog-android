package dev.healthlog.android.models

import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * **The counted units a stored dose may end in.**
 *
 * The web stores a dose as "{amount} {unit}" with the raw word of the unit: "2
 * tablets", also for a German account. The units of strength (mg, ml, g) read
 * the same in every language and are not listed. The app offers no unit to pick,
 * so a word shows only once a server has stored it.
 */
enum class MedicationDoseUnit(override val rawValue: String) : RawRepresentable {
    tablets("tablets"),
    capsules("capsules"),
    drops("drops"),
    puffs("puffs"),
    sprays("sprays"),
    pieces("pieces"),
    sachets("sachets"),
    pumps("pumps"),

    /** Of something nobody weighs, see [Medication.isUnmeasured]. */
    applications("applications"),
    ;

    /** The unit in the reader's language, for one or for several. */
    fun label(isOne: Boolean): String = localized(if (isOne) words.first else words.second)

    private val words: Pair<String, String>
        get() = when (this) {
            tablets -> "medications.dose.unit.tablets.one" to "medications.dose.unit.tablets.other"
            capsules -> "medications.dose.unit.capsules.one" to "medications.dose.unit.capsules.other"
            drops -> "medications.dose.unit.drops.one" to "medications.dose.unit.drops.other"
            puffs -> "medications.dose.unit.puffs.one" to "medications.dose.unit.puffs.other"
            sprays -> "medications.dose.unit.sprays.one" to "medications.dose.unit.sprays.other"
            pieces -> "medications.dose.unit.pieces.one" to "medications.dose.unit.pieces.other"
            sachets -> "medications.dose.unit.sachets.one" to "medications.dose.unit.sachets.other"
            pumps -> "medications.dose.unit.pumps.one" to "medications.dose.unit.pumps.other"
            applications -> "medications.dose.unit.applications.one" to "medications.dose.unit.applications.other"
        }
}

/**
 * **A stored dose as it is read, never as it is written.**
 *
 * Only a dose of exactly one amount and one known unit is worded; everything
 * else, the person's own words included, stays as stored. The editor keeps
 * showing and sending the stored text, so a unit this app does not know
 * survives every edit unchanged.
 */
object MedicationDoseText {
    data class Amount(val text: String, val value: Double)

    private val number = Regex("[0-9]+(?:[.,][0-9]+)?")

    fun shown(stored: String, locale: Locale = AppLanguage.current.formattingLocale): String {
        val (amount, unit) = split(stored) ?: return stored
        // Half a tablet reads as one: "0,5 Tablette".
        val label = unit.label(isOne = amount.value <= 1)
        val separator = DecimalFormatSymbols.getInstance(locale).decimalSeparator
        return "${amount.text.replace(',', separator).replace('.', separator)}\u00A0$label"
    }

    /** The amount and the known unit of a stored dose, null for any other text. */
    fun split(stored: String): Pair<Amount, MedicationDoseUnit>? {
        val parts = stored.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.size != 2 || !number.matches(parts[0])) return null
        val unit = MedicationDoseUnit.entries.fromRawValue(parts[1].lowercase(Locale.ROOT)) ?: return null
        return Amount(text = parts[0], value = parts[0].replace(',', '.').toDouble()) to unit
    }
}

/** The dose in the reader's language, for the medication as a whole. That of one time of its plan is [plannedDose]. */
val Medication.shownDose: String
    get() = plannedDose(slot = null).text

// omitted: bundle: only the doctor's report of iOS words a dose in another language than the app's; here the server writes the report
